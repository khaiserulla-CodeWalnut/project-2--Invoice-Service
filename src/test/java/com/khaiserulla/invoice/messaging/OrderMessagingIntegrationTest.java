package com.khaiserulla.invoice.messaging;

import com.khaiserulla.invoice.model.Customer;
import com.khaiserulla.invoice.repository.CustomerRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.amqp.core.AmqpAdmin;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import tools.jackson.databind.json.JsonMapper;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "invoice.relay.initial-delay-ms=3600000")
@ActiveProfiles("messaging")
@Testcontainers
class OrderMessagingIntegrationTest {
    @Container static final PostgreSQLContainer db = new PostgreSQLContainer("postgres:17");
    @Container static final RabbitMQContainer broker = new RabbitMQContainer("rabbitmq:4-management");

    @DynamicPropertySource
    static void configure(DynamicPropertyRegistry settings) {
        settings.add("spring.datasource.url", db::getJdbcUrl);
        settings.add("spring.datasource.username", db::getUsername);
        settings.add("spring.datasource.password", db::getPassword);
        settings.add("spring.rabbitmq.host", broker::getHost);
        settings.add("spring.rabbitmq.port", broker::getAmqpPort);
        settings.add("spring.rabbitmq.username", broker::getAdminUsername);
        settings.add("spring.rabbitmq.password", broker::getAdminPassword);
    }

    @Autowired RabbitTemplate rabbit;
    @Autowired CustomerRepository customers;
    @Autowired JdbcTemplate jdbc;
    @Autowired OrderInvoiceService orders;
    @Autowired JsonMapper json;
    @Autowired AmqpAdmin admin;
    @Autowired InvoiceOutboxRelay relay;

    @BeforeEach
    void resetOutbox() {
        // Only this test class uses this disposable database. Drive relay attempts explicitly.
        jdbc.update("DELETE FROM invoice_outbox");
    }

    @Test
    void unroutableEventStaysPendingAndPublishesOriginalSnapshotOnceAfterBinding() {
        long customer = customer();
        Message source = event(customer, 9, "999.99", 18);
        send(source);
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertEquals(1, invoiceCount(customer)));
        UUID id = jdbc.queryForObject("SELECT event_id FROM invoice_outbox", UUID.class);
        assertNotEquals(source.getMessageProperties().getMessageId(), id.toString());

        relay.publishPending();
        assertEquals(1, jdbc.queryForObject("""
                SELECT count(*) FROM invoice_outbox WHERE published_at IS NULL AND next_attempt_at > now()
                """, Integer.class));

        // The invoice may change before the next send. Publish the snapshot captured at creation.
        jdbc.update("UPDATE invoices SET status='PAID' WHERE customer_id=?", customer);
        Queue audit = new Queue("audit.invoice-generated", true);
        admin.declareQueue(audit);
        try {
            admin.declareBinding(BindingBuilder.bind(audit).to(new TopicExchange("invoices")).with("invoice.generated"));
            jdbc.update("UPDATE invoice_outbox SET next_attempt_at = now()");
            relay.publishPending();
            Message delivery = rabbit.receive(audit.getName(), 5000);
            assertNotNull(delivery);
            var headers = delivery.getMessageProperties();
            assertEquals("application/json", headers.getContentType());
            assertEquals(MessageDeliveryMode.PERSISTENT, headers.getReceivedDeliveryMode());
            assertEquals(id.toString(), headers.getMessageId());
            assertEquals("invoices", headers.getReceivedExchange());
            assertEquals("invoice.generated", headers.getReceivedRoutingKey());
            var body = json.readTree(delivery.getBody());
            assertEquals(id.toString(), body.get("eventId").asString());
            assertEquals("InvoiceGenerated", body.get("eventType").asString());
            assertTrue(body.get("version").isIntegralNumber());
            assertEquals(1, body.get("version").asInt());
            assertDoesNotThrow(() -> java.time.Instant.parse(body.get("occurredAt").asString()));
            assertEquals(9L, body.get("orderId").longValue());
            assertEquals(customer, body.get("customerId").longValue());
            assertEquals(jdbc.queryForObject("SELECT id FROM invoices WHERE customer_id=?", Long.class, customer),
                    body.get("invoiceId").longValue());
            assertEquals(new BigDecimal("1179.99"), body.get("totalAmount").decimalValue());
            assertEquals("ISSUED", body.get("status").asString());
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM invoice_outbox WHERE published_at IS NOT NULL",
                    Integer.class));
            jdbc.update("UPDATE invoice_outbox SET next_attempt_at = now()");
            relay.publishPending();
            assertNull(rabbit.receive(audit.getName(), 250));
        } finally {
            admin.deleteQueue(audit.getName());
        }
    }

    @Test
    void failureSavingOutboundEventRollsBackInvoiceAndReceipt() {
        long customer = customer();
        var order = json.readValue(event(customer, 10, "10.00", 0).getBody(), OrderPlaced.class);
        jdbc.execute("ALTER TABLE invoice_outbox ADD CONSTRAINT reject_test_event CHECK (false)");
        try {
            assertThrows(org.springframework.dao.DataIntegrityViolationException.class, () -> orders.process(order));
            assertEquals(0, invoiceCount(customer));
            assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM processed_orders WHERE event_id=?",
                    Integer.class, order.eventId()));
        } finally {
            jdbc.execute("ALTER TABLE invoice_outbox DROP CONSTRAINT reject_test_event");
        }
        orders.process(order);
        assertEquals(1, invoiceCount(customer));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM invoice_outbox", Integer.class));
    }


    @Test
    void replayCreatesOneInvoiceAndNextOrderStillProcesses() {
        long customer = customer();
        Message first = event(customer, 3, "999.99", 18);
        send(first);
        send(first);
        // The second order follows the replay on the single consumer and exercises the largest total.
        send(event(customer, 4, "9999999999.99", 100));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertEquals(2, invoiceCount(customer)));
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM invoice_outbox", Integer.class));
        assertEquals(new BigDecimal("1179.99"), total(customer, 3));
        assertEquals(new BigDecimal("19999999999.98"), total(customer, 4));
    }

    @Test
    void failedOrderRollsBackClaimAndGoesToDeadLetterQueue() {
        Message missing = event(Long.MAX_VALUE, 5, "20.00", 0);
        send(missing);
        Message rejected = rabbit.receive(OrderMessaging.DLQ, 10000);
        assertNotNull(rejected);
        assertArrayEquals(missing.getBody(), rejected.getBody());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM processed_orders WHERE order_id=5", Integer.class));
    }

    @Test
    void mismatchedMessageIdIsDeadLetteredBeforeCreatingAnInvoice() {
        long customer = customer();
        Message invalid = event(customer, 7, "10.00", 0);
        invalid.getMessageProperties().setMessageId(UUID.randomUUID().toString());
        send(invalid);
        Message rejected = rabbit.receive(OrderMessaging.DLQ, 10000);
        assertNotNull(rejected);
        assertArrayEquals(invalid.getBody(), rejected.getBody());
        assertEquals(0, invoiceCount(customer));
    }

    @Test
    void retriesTheWholeTransactionAfterATemporaryDatabaseFailure() {
        long customer = customer();
        // A PostgreSQL sequence survives rollback, so only the first attempt fails.
        jdbc.execute("CREATE SEQUENCE retry_attempt");
        jdbc.execute("""
                CREATE FUNCTION fail_first_link() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN
                    IF nextval('retry_attempt') = 1 THEN
                        RAISE EXCEPTION 'simulated serialization failure' USING ERRCODE = '40001';
                    END IF;
                    RETURN NEW;
                END $$
                """);
        jdbc.execute("""
                CREATE TRIGGER fail_first_link BEFORE UPDATE ON processed_orders
                FOR EACH ROW WHEN (NEW.order_id = 8) EXECUTE FUNCTION fail_first_link()
                """);
        send(event(customer, 8, "100.00", 18));
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> assertEquals(1, invoiceCount(customer)));
        assertEquals(2L, jdbc.queryForObject("SELECT last_value FROM retry_attempt", Long.class));
        assertEquals(new BigDecimal("118.00"), total(customer, 8));
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void changedReplayWarnsWithoutLoggingPayloadOrChangingInvoice(CapturedOutput output) {
        long customer = customer();
        String body = new String(event(customer, 81, "10.00", 0).getBody(), StandardCharsets.UTF_8);
        var original = json.readValue(body, OrderPlaced.class);
        String warning = "Ignoring conflicting OrderPlaced replay for eventId=" + original.eventId();
        orders.process(original);
        orders.process(json.readValue(body.replace("10.00", "10.0"), OrderPlaced.class));
        assertFalse(output.getAll().contains(warning));

        orders.process(json.readValue(body.replace("Mobile", "Private replay description"), OrderPlaced.class));
        assertTrue(output.getAll().contains(warning));
        assertFalse(output.getAll().contains("Private replay description"));
        assertEquals(1, invoiceCount(customer));
        assertEquals(new BigDecimal("10.00"), total(customer, 81));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM invoice_outbox", Integer.class));
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void legacyReceiptOnlyWarnsForAKnownOrderMismatch(CapturedOutput output) {
        long customer = customer();
        String body = new String(event(customer, 82, "10.00", 0).getBody(), StandardCharsets.UTF_8);
        var original = json.readValue(body, OrderPlaced.class);
        jdbc.update("INSERT INTO processed_orders (event_id, order_id) VALUES (?, ?)", original.eventId(), 82);
        String warning = "Ignoring conflicting OrderPlaced replay for eventId=" + original.eventId();
        orders.process(original);
        assertFalse(output.getAll().contains(warning));
        orders.process(json.readValue(body.replace("\"orderId\":82", "\"orderId\":83"), OrderPlaced.class));
        assertTrue(output.getAll().contains(warning));
        assertEquals(0, invoiceCount(customer));
    }

    @Test
    void competingTransactionsCreateOneInvoice() throws Exception {
        long customer = customer();
        var placed = json.readValue(event(customer, 6, "10.00", 0).getBody(), OrderPlaced.class);
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var one = pool.submit(() -> { start.await(); orders.process(placed); return null; });
            var two = pool.submit(() -> { start.await(); orders.process(placed); return null; });
            start.countDown();
            one.get(10, TimeUnit.SECONDS);
            two.get(10, TimeUnit.SECONDS);
        }
        assertEquals(1, invoiceCount(customer));
        assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM invoice_outbox", Integer.class));
        assertEquals(new BigDecimal("10.00"), total(customer, 6));
    }

    private long customer() {
        return customers.save(new Customer("Mira", UUID.randomUUID() + "@example.com")).getId();
    }

    private Message event(long customer, long order, String amount, int taxRate) {
        UUID id = UUID.randomUUID();
        String body = """
                {"eventId":"%s","eventType":"OrderPlaced","version":1,
                 "occurredAt":"2026-12-29T08:30:56.035864300Z","orderId":%d,"customerId":%d,
                 "description":"Mobile","amount":%s,"taxRate":%d}
                """.formatted(id, order, customer, amount, taxRate);
        return MessageBuilder.withBody(body.getBytes(StandardCharsets.UTF_8))
                .setContentType("application/json").setMessageId(id.toString()).build();
    }

    private void send(Message message) {
        rabbit.send("orders", "order.placed", message);
    }

    private int invoiceCount(long customer) {
        return jdbc.queryForObject("SELECT count(*) FROM invoices WHERE customer_id=?", Integer.class, customer);
    }

    private BigDecimal total(long customer, long order) {
        return jdbc.queryForObject("""
                SELECT i.total_amount FROM invoices i JOIN processed_orders p ON p.invoice_id=i.id
                WHERE i.customer_id=? AND p.order_id=? AND i.status='ISSUED'
                """, BigDecimal.class, customer, order);
    }
}
