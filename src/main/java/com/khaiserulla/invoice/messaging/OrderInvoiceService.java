package com.khaiserulla.invoice.messaging;

import com.khaiserulla.invoice.service.InvoiceService;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
@Profile("messaging")
class OrderInvoiceService {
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
        // Concurrent deliveries wait on the primary key. A rollback releases the claim.
        int claimed = jdbc.update("""
                INSERT INTO processed_orders (event_id, order_id) VALUES (?, ?)
                ON CONFLICT (event_id) DO NOTHING
                """, event.eventId(), event.orderId());
        if (claimed == 0) {
            return;
        }

        var invoice = invoices.createInvoice(event.invoiceRequest());
        jdbc.update("UPDATE processed_orders SET invoice_id = ? WHERE event_id = ?",
                invoice.id(), event.eventId());

        // Freeze the original ISSUED snapshot before commit, including the ID used on every retry.
        var generated = InvoiceGenerated.from(event.orderId(), invoice);
        jdbc.update("""
                INSERT INTO invoice_outbox (event_id, source_event_id, payload) VALUES (?, ?, ?)
                """, generated.eventId(), event.eventId(), json.writeValueAsString(generated));
    }
}
