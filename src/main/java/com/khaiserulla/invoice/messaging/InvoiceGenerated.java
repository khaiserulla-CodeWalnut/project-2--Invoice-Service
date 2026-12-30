package com.khaiserulla.invoice.messaging;

import com.khaiserulla.invoice.dto.InvoiceResponse;
import com.khaiserulla.invoice.model.InvoiceStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

record InvoiceGenerated(UUID eventId, String eventType, int version, Instant occurredAt,
                        long orderId, long invoiceId, long customerId, BigDecimal totalAmount,
                        InvoiceStatus status) {

    static InvoiceGenerated from(long orderId, InvoiceResponse invoice) {
        return new InvoiceGenerated(UUID.randomUUID(), "InvoiceGenerated", 1, Instant.now(),
                orderId, invoice.id(), invoice.customerId(), invoice.totalAmount(), invoice.status());
    }
}
