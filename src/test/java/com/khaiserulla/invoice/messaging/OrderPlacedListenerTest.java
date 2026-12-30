package com.khaiserulla.invoice.messaging;

import com.khaiserulla.invoice.exception.CustomerNotFoundException;
import jakarta.validation.Validation;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.dao.DataAccessResourceFailureException;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.Mockito.*;

// Unit tests for the OrderPlaced consumer. Anything that leaves receive() is rejected without requeue
// (default-requeue-rejected=false), and the queue dead-letters it to invoice-service.order-placed.dlq.
class OrderPlacedListenerTest {
    private final OrderInvoiceService orders = mock(OrderInvoiceService.class);
    private final OrderPlacedListener listener = new OrderPlacedListener(
            Validation.buildDefaultValidatorFactory().getValidator(), orders);

    private static final String EVENT_ID = "6f1c2a4e-8b3d-4c1a-9e2f-1a2b3c4d5e6f";

    // The OrderPlaced v1 sample from EVENTS.md
    private static final String VALID = """
            {"eventId":"6f1c2a4e-8b3d-4c1a-9e2f-1a2b3c4d5e6f","eventType":"OrderPlaced","version":1,\
            "occurredAt":"2026-12-29T11:30:00Z","orderId":42,"customerId":2,"description":"Laptop",\
            "amount":999.99,"taxRate":18}""";

    // ---------- valid event ----------

    @Test
    void validEventIsProcessedWithEveryField() {
        listener.receive(message(VALID, EVENT_ID));

        var captor = ArgumentCaptor.forClass(OrderPlaced.class);
        verify(orders).process(captor.capture());
        var event = captor.getValue();
        assertEquals(UUID.fromString(EVENT_ID), event.eventId());
        assertEquals("OrderPlaced", event.eventType());
        assertEquals(1, event.version());
        assertEquals(Instant.parse("2026-12-29T11:30:00Z"), event.occurredAt());
        assertEquals(42L, event.orderId());
        assertEquals(2L, event.customerId());
        assertEquals("Laptop", event.description());
        assertEquals(new BigDecimal("999.99"), event.amount());
        assertEquals(new BigDecimal("18"), event.taxRate());
    }

    @Test
    void uppercaseMessageIdStillMatchesTheEventId() {
        listener.receive(message(VALID, EVENT_ID.toUpperCase()));

        verify(orders).process(any());
    }

    // ---------- rejected before processing ----------

    static Stream<Arguments> invalidPayloads() {
        return Stream.of(
                arguments("unsupported version", "\"version\":1", "\"version\":2"),
                arguments("version as a decimal", "\"version\":1", "\"version\":1.0"),
                arguments("wrong event type", "\"eventType\":\"OrderPlaced\"", "\"eventType\":\"OrderCreated\""),
                arguments("missing orderId", "\"orderId\":42,", ""),
                arguments("customerId zero", "\"customerId\":2", "\"customerId\":0"),
                arguments("amount as text", "\"amount\":999.99", "\"amount\":\"999.99\""),
                arguments("amount with 3 decimals", "\"amount\":999.99", "\"amount\":999.999"),
                arguments("tax rate above 100", "\"taxRate\":18", "\"taxRate\":101"),
                arguments("blank description", "\"description\":\"Laptop\"", "\"description\":\"  \""));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("invalidPayloads")
    void invalidPayloadIsRejectedWithoutProcessing(String name, String find, String replace) {
        String body = VALID.replace(find, replace);
        assertNotEquals(VALID, body, "the replacement must change the sample");

        assertThrows(AmqpRejectAndDontRequeueException.class, () -> listener.receive(message(body, EVENT_ID)));
        verifyNoInteractions(orders);
    }

    @Test
    void brokenJsonIsRejected() {
        assertThrows(AmqpRejectAndDontRequeueException.class, () -> listener.receive(message("{not json", EVENT_ID)));
        verifyNoInteractions(orders);
    }

    @Test
    void validEventFollowedBySecondObjectIsRejected() {
        assertThrows(AmqpRejectAndDontRequeueException.class,
                () -> listener.receive(message(VALID + " " + VALID, EVENT_ID)));
        verifyNoInteractions(orders);
    }

    @Test
    void missingMessageIdIsRejected() {
        assertThrows(AmqpRejectAndDontRequeueException.class, () -> listener.receive(message(VALID, null)));
        verifyNoInteractions(orders);
    }

    @Test
    void messageIdDifferentFromEventIdIsRejected() {
        String other = "00000000-0000-4000-8000-000000000001";

        assertThrows(AmqpRejectAndDontRequeueException.class, () -> listener.receive(message(VALID, other)));
        verifyNoInteractions(orders);
    }

    // ---------- retries and the dead-letter cases ----------

    @Test
    void databaseErrorIsRetriedAndThenSucceeds() {
        doThrow(new DataAccessResourceFailureException("db down"))
                .doThrow(new DataAccessResourceFailureException("db down"))
                .doNothing()
                .when(orders).process(any());

        assertDoesNotThrow(() -> listener.receive(message(VALID, EVENT_ID)));
        verify(orders, times(3)).process(any());     // first try + 2 retries
    }

    @Test
    void databaseErrorAfterAllRetriesLeavesTheListenerSoItIsDeadLettered() {
        doThrow(new DataAccessResourceFailureException("db down")).when(orders).process(any());

        var thrown = assertThrows(RuntimeException.class, () -> listener.receive(message(VALID, EVENT_ID)));
        assertTrue(causedBy(thrown, DataAccessResourceFailureException.class), thrown.toString());
        verify(orders, times(3)).process(any());     // no more than 3 attempts
    }

    @Test
    void unknownCustomerIsNotRetriedAndIsDeadLettered() {
        doThrow(new CustomerNotFoundException(2L)).when(orders).process(any());

        var thrown = assertThrows(RuntimeException.class, () -> listener.receive(message(VALID, EVENT_ID)));
        assertTrue(causedBy(thrown, CustomerNotFoundException.class), thrown.toString());
        verify(orders, times(1)).process(any());     // retrying can't create the customer
    }

    // ---------- helpers ----------

    private static Message message(String json, String messageId) {
        var properties = new MessageProperties();
        properties.setMessageId(messageId);
        properties.setContentType("application/json");
        return new Message(json.getBytes(StandardCharsets.UTF_8), properties);
    }

    // True if the exception or anything in its cause chain is of this type
    private static boolean causedBy(Throwable thrown, Class<? extends Throwable> type) {
        for (Throwable t = thrown; t != null; t = t.getCause()) {
            if (type.isInstance(t)) {
                return true;
            }
        }
        return false;
    }
}
