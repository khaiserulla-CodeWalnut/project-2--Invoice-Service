package com.khaiserulla.invoice.messaging;

import jakarta.validation.Validator;
import java.time.Duration;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.context.annotation.Profile;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;

@Component
@Profile("messaging")
class OrderPlacedListener {
    private final JsonMapper json = JsonMapper.builder()
            .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
            .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();
    private final RetryTemplate retry = new RetryTemplate(RetryPolicy.builder()
            .includes(DataAccessException.class, TransactionException.class)
            .maxRetries(2).delay(Duration.ofMillis(250)).multiplier(2).build());
    private final Validator validator;
    private final OrderInvoiceService orders;

    OrderPlacedListener(Validator validator, OrderInvoiceService orders) {
        this.validator = validator;
        this.orders = orders;
    }

    @RabbitListener(queues = OrderMessaging.QUEUE)
    public void receive(Message message) {
        OrderPlaced event;
        try {
            event = json.readValue(message.getBody(), OrderPlaced.class);
        } catch (JacksonException invalid) {
            throw new AmqpRejectAndDontRequeueException("Malformed OrderPlaced JSON", invalid);
        }
        String messageId = message.getMessageProperties().getMessageId();
        if (event == null || !validator.validate(event).isEmpty()
                || !event.eventId().toString().equalsIgnoreCase(messageId)) {
            throw new AmqpRejectAndDontRequeueException("Invalid OrderPlaced v1 payload or message_id");
        }

        // Each attempt enters a fresh transaction. Unknown customers bypass database retries.
        retry.invoke(() -> orders.process(event));
    }
}
