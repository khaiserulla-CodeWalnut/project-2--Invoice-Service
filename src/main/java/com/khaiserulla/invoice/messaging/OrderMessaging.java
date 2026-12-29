package com.khaiserulla.invoice.messaging;

import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Declarables;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@Profile("messaging")
class OrderMessaging {
    static final String INVOICES = "invoices";
    static final String GENERATED_KEY = "invoice.generated";
    static final String QUEUE = "invoice-service.order-placed";
    static final String DLQ = QUEUE + ".dlq";

    @Bean
    Declarables orderBindings() {
        var orders = new TopicExchange("orders", true, false);
        Queue queue = QueueBuilder.durable(QUEUE)
                .deadLetterExchange("")
                .deadLetterRoutingKey(DLQ)
                .build();
        return new Declarables(orders, new TopicExchange(INVOICES, true, false), new Queue(DLQ, true), queue,
                BindingBuilder.bind(queue).to(orders).with("order.placed"));
    }
}
