package com.khaiserulla.invoice.messaging;

import com.khaiserulla.invoice.service.InvoiceService;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@Profile("messaging")
class OrderInvoiceService {
    private static final Logger log = LoggerFactory.getLogger(OrderInvoiceService.class);
    private final JdbcTemplate jdbc;
    private final InvoiceService invoices;
    private final JsonMapper json;

    OrderInvoiceService(JdbcTemplate jdbc, InvoiceService invoices, JsonMapper json) {
        this.json = json;
        this.jdbc = jdbc;
        this.invoices = invoices;
    }

    @Transactional
    public void process(OrderPlaced event) {
        // Compare parsed v1 fields in a fixed order. Decimal scale and JSON formatting are immaterial.
        String payload = json.writeValueAsString(List.of(event.eventType(), event.version(),
                event.occurredAt().toString(), event.orderId(), event.customerId(), event.description(),
                event.amount().stripTrailingZeros().toPlainString(), event.taxRate().stripTrailingZeros().toPlainString()));
        // Concurrent deliveries wait on the primary key. A rollback releases the claim.
        int claimed = jdbc.update("""
                INSERT INTO processed_orders (event_id, order_id, payload_hash)
                VALUES (?, ?, sha256(convert_to(?, 'UTF8')))
                ON CONFLICT (event_id) DO NOTHING
                """, event.eventId(), event.orderId(), payload);
        if (claimed == 0) {
            Boolean conflict = jdbc.queryForObject("""
                    SELECT order_id <> ? OR payload_hash <> sha256(convert_to(?, 'UTF8'))
                    FROM processed_orders WHERE event_id = ?
                    """, Boolean.class, event.orderId(), payload, event.eventId());
            if (Boolean.TRUE.equals(conflict)) {
                log.warn("Ignoring conflicting OrderPlaced replay for eventId={}", event.eventId());
            }
            return;
        }

        var invoice = invoices.createInvoice(event.invoiceRequest());
        jdbc.update("UPDATE processed_orders SET invoice_id = ? WHERE event_id = ?",
                invoice.id(), event.eventId());

        // Freeze the original ISSUED snapshot before commit, including the ID used on every retry.
        var generated = InvoiceGenerated.from(event.orderId(), invoice);
        jdbc.update("""
                INSERT INTO invoice_outbox (event_id, source_event_id, payload, traceparent) VALUES (?, ?, ?, ?)
                """, generated.eventId(), event.eventId(), json.writeValueAsString(generated), OutboxTrace.current());
        // IDs only, no payload. Logged inside the consumer's span, so the line carries the order's trace ID.
        log.info("Invoice {} created for order {}, InvoiceGenerated event {} queued",
                invoice.id(), event.orderId(), generated.eventId());
    }
}
