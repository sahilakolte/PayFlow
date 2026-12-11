package com.payflow.webhooks;

import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;

/**
 * payflow.events (topic, from payments-api) -> webhooks.deliver
 * failed deliveries go to webhooks.retry.N with a message ttl, when the ttl runs out
 * rabbit dead letters them back to webhooks.deliver. After the last attempt -> webhooks.dlq
 */
@Configuration
public class RabbitTopology {

    public static final String EVENTS = "payflow.events";
    public static final String WEBHOOKS = "payflow.webhooks";
    public static final String DELIVER_QUEUE = "webhooks.deliver";
    public static final String DLQ = "webhooks.dlq";

    public static String retryQueue(int attempt) {
        return "webhooks.retry." + attempt;
    }

    @Bean
    Declarables topology(WebhookProperties props) {
        TopicExchange events = new TopicExchange(EVENTS, true, false);
        DirectExchange webhooks = new DirectExchange(WEBHOOKS, true, false);
        Queue deliver = QueueBuilder.durable(DELIVER_QUEUE).build();
        Queue dlq = QueueBuilder.durable(DLQ).build();

        List<org.springframework.amqp.core.Declarable> all = new ArrayList<>(List.of(events, webhooks, deliver, dlq,
                BindingBuilder.bind(deliver).to(events).with("#"),
                BindingBuilder.bind(deliver).to(webhooks).with("deliver"),
                BindingBuilder.bind(dlq).to(webhooks).with("dead")));

        for (int i = 1; i < props.maxAttempts(); i++) {
            all.add(QueueBuilder.durable(retryQueue(i))
                    .deadLetterExchange(WEBHOOKS)
                    .deadLetterRoutingKey("deliver")
                    .build());
        }
        return new Declarables(all);
    }
}
