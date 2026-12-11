package com.payflow.webhooks;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class DispatcherTest {

    private HttpServer server;
    private final AtomicReference<String> signature = new AtomicReference<>();
    private volatile int replyWith = 200;

    private final AttemptRepository attempts = mock(AttemptRepository.class);
    private final RabbitTemplate rabbit = mock(RabbitTemplate.class);
    private Dispatcher dispatcher;
    private String url;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/hook", ex -> {
            signature.set(ex.getRequestHeaders().getFirst(Signer.HEADER));
            ex.getRequestBody().readAllBytes();
            ex.sendResponseHeaders(replyWith, -1);
            ex.close();
        });
        server.start();
        url = "http://127.0.0.1:" + server.getAddress().getPort() + "/hook";
        var props = new WebhookProperties("whsec_test", 3, 1000, 2000, List.of());
        dispatcher = new Dispatcher(props, attempts, rabbit, new ObjectMapper());
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private Message event(Integer attempt) {
        String body = "{\"id\":\"evt_1\",\"type\":\"payment_intent.succeeded\",\"merchant_id\":\"mer_1\",\"webhook_url\":\"" + url + "\"}";
        MessageProperties mp = new MessageProperties();
        if (attempt != null) {
            mp.setHeader(Dispatcher.ATTEMPT_HEADER, attempt);
        }
        return new Message(body.getBytes(StandardCharsets.UTF_8), mp);
    }

    @Test
    void successIsRecordedAndSigned() {
        dispatcher.onMessage(event(null));

        assertThat(signature.get()).startsWith("t=").contains(",v1=");
        verify(attempts).save(eq("evt_1"), eq("payment_intent.succeeded"), eq("mer_1"), eq(url), eq(1), eq(200),
                eq(true), any(), anyLong(), any());
        verify(rabbit, never()).send(anyString(), anyString(), any(Message.class));
    }

    @Test
    void failureGoesToRetryQueueWithBackoff() {
        replyWith = 500;
        dispatcher.onMessage(event(null));

        ArgumentCaptor<Message> sent = ArgumentCaptor.forClass(Message.class);
        verify(rabbit).send(eq(""), eq("webhooks.retry.1"), sent.capture());
        MessageProperties mp = sent.getValue().getMessageProperties();
        assertThat((Integer) mp.getHeader(Dispatcher.ATTEMPT_HEADER)).isEqualTo(2);
        assertThat(Long.parseLong(mp.getExpiration())).isBetween(500L, 1000L);
    }

    @Test
    void lastAttemptGoesToDlq() {
        replyWith = 503;
        dispatcher.onMessage(event(3));

        verify(rabbit).send(eq(RabbitTopology.WEBHOOKS), eq("dead"), any(Message.class));
        verify(attempts).save(anyString(), anyString(), anyString(), anyString(), eq(3), eq(503), eq(false),
                anyString(), anyLong(), eq(null));
    }

    @Test
    void unreachableMerchantIsRetried() {
        server.stop(0);
        dispatcher.onMessage(event(1));
        verify(rabbit).send(eq(""), eq("webhooks.retry.1"), any(Message.class));
        verify(attempts).save(anyString(), anyString(), anyString(), anyString(), anyInt(), eq(null), anyBoolean(),
                anyString(), anyLong(), any());
    }
}
