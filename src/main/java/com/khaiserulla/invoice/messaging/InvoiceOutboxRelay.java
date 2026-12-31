package com.khaiserulla.invoice.messaging;

import io.opentelemetry.context.Scope;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@Profile("messaging")
class InvoiceOutboxRelay {
    private static final Logger log = LoggerFactory.getLogger(InvoiceOutboxRelay.class);
    private final JdbcTemplate jdbc;
    private final RabbitTemplate rabbit;

    InvoiceOutboxRelay(JdbcTemplate jdbc, RabbitTemplate rabbit) {
        this.jdbc = jdbc;
        this.rabbit = rabbit;
    }

    @Scheduled(fixedDelay = 1000, initialDelayString = "${invoice.relay.initial-delay-ms:1000}")
    void publishPending() {
        for (int count = 0; count < 25; count++) {
            // One short, atomic claim. A crash releases the event for retry after ten seconds.
            var rows = jdbc.query("""
                    UPDATE invoice_outbox SET next_attempt_at = now() + interval '10 seconds'
                    WHERE event_id = (
                        SELECT event_id FROM invoice_outbox
                        WHERE published_at IS NULL AND next_attempt_at <= now()
                        ORDER BY next_attempt_at, event_id LIMIT 1 FOR UPDATE SKIP LOCKED
                    )
                    RETURNING event_id, payload, traceparent
                    """, (rs, n) -> new Pending(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3)));
            if (rows.isEmpty()) {
                return;
            }
            var event = rows.getFirst();
            try {
                if (!publish(event)) {
                    log.warn("Invoice event {} was returned or negatively acknowledged, will retry", event.id());
                    return;
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return;
            } catch (AmqpException | ExecutionException | TimeoutException failure) {
                log.warn("Invoice event {} awaiting retry", event.id(), failure);
                return;
            }
            jdbc.update("UPDATE invoice_outbox SET published_at = now() WHERE event_id = ? AND published_at IS NULL",
                    event.id());
        }
    }

    private boolean publish(Pending event) throws InterruptedException, ExecutionException, TimeoutException {
        var message = MessageBuilder.withBody(event.payload().getBytes(StandardCharsets.UTF_8))
                .setContentType("application/json")
                .setDeliveryMode(MessageDeliveryMode.PERSISTENT)
                .setMessageId(event.id().toString())
                .build();
        var correlation = new CorrelationData();
        // Continue the trace of the OrderPlaced message that created the row
        try (Scope ignored = OutboxTrace.resume(event.traceparent())) {
            rabbit.send(OrderMessaging.INVOICES, OrderMessaging.GENERATED_KEY, message, correlation);
        }
        var confirm = correlation.getFuture().get(5, TimeUnit.SECONDS);
        // A broker can ACK a publish even when no queue matched its routing key.
        return confirm.ack() && correlation.getReturned() == null;
    }

    private record Pending(UUID id, String payload, String traceparent) {}
}
