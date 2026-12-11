package com.payflow.payments.infra;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Polls the outbox and sends rows to ledger-service / rabbitmq.
 * skip locked lets every pod run this without sending the same row twice.
 */
@Component
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    record Row(long id, String kind, String ref, String payload, int attempts) {
    }

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final LedgerClient ledger;
    private final RabbitTemplate rabbit;

    public OutboxRelay(JdbcTemplate jdbc, TransactionTemplate tx, LedgerClient ledger, RabbitTemplate rabbit) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.ledger = ledger;
        this.rabbit = rabbit;
    }

    @Scheduled(fixedDelayString = "${payflow.outbox-delay-ms:500}")
    public void run() {
        try {
            Integer sent = tx.execute(s -> sendBatch());
            if (sent != null && sent == 20) {
                run(); // more waiting, keep going
            }
        } catch (Exception e) {
            log.warn("outbox relay failed: {}", e.getMessage());
        }
    }

    private int sendBatch() {
        List<Row> rows = jdbc.query(
                "select id, kind, ref, payload, attempts from outbox where status = 'PENDING' "
                        + "and next_try_at <= now() order by id limit 20 for update skip locked",
                (rs, i) -> new Row(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getInt(5)));
        for (Row row : rows) {
            try {
                send(row);
                jdbc.update("update outbox set status = 'SENT', sent_at = now(), attempts = attempts + 1 where id = ?",
                        row.id());
            } catch (Exception e) {
                int wait = (int) Math.min(60, Math.pow(2, row.attempts()));
                String err = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                log.warn("outbox send failed kind={} ref={} attempt={} error={}", row.kind(), row.ref(),
                        row.attempts() + 1, err);
                jdbc.update("update outbox set attempts = attempts + 1, last_error = ?, "
                                + "next_try_at = now() + make_interval(secs => ?) where id = ?",
                        err.length() > 500 ? err.substring(0, 500) : err, wait, row.id());
            }
        }
        return rows.size();
    }

    private void send(Row row) {
        if (Outbox.LEDGER.equals(row.kind())) {
            ledger.post(row.payload());
        } else {
            MessageProperties mp = new MessageProperties();
            mp.setContentType("application/json");
            mp.setMessageId(row.ref());
            Message msg = new Message(row.payload().getBytes(StandardCharsets.UTF_8), mp);
            String routingKey = row.ref().substring(row.ref().indexOf(':') + 1);
            rabbit.invoke(ops -> {
                ops.send(RabbitConfig.EVENTS_EXCHANGE, routingKey, msg);
                ops.waitForConfirmsOrDie(5000);
                return null;
            });
        }
    }
}
