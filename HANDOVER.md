# Handover - Project 2: Invoice Service

Built by Khaiser (Round 1), handing over to Asif for Round 2.

Follow the README to run it. Everything should work from Swagger once the database is up.

## What's done

- Project setup with Spring Boot 4.2.1, PostgreSQL 17 in Docker
- Entities: `Customer`, `Invoice` (many invoices -> one customer), `InvoiceStatus` (ISSUED, PAID, CANCELLED)
- 3 APIs: create customer, get customer, create invoice
- Tax and total calculated in `InvoiceService`, the client can't send them
- Validation on the request DTOs (`@NotBlank`, `@Email`, `@Positive`, `@Digits`, tax rate 0-100)
- 404 and 409 handled with `@ResponseStatus` on the exception classes
- Swagger UI

## What you add in Round 2

- `GET /invoices/{id}`
- List invoices for a customer, with pagination
- Update invoice status (Paid / Cancelled). `Invoice` already has `setStatus` for this.
- Global error handling (`@RestControllerAdvice`). Right now a validation error returns Spring's default body, which is very long. Something like `{"amount": "must be greater than 0"}` would be much nicer.

## What to test on my code

- `CustomerService`: duplicate email throws, missing customer throws, save returns the new id
- `InvoiceService`: tax maths, including rounding (999.99 at 18% should give tax 180.00, total 1179.99), missing customer throws
- Controllers with MockMvc: 201 on success, 400 on bad input, 404 and 409 on errors
- One integration test with a real PostgreSQL (Testcontainers)

## Things that tripped me up

- **Timezone error on startup.** Java on Windows reports India's timezone as `Asia/Calcutta`, and PostgreSQL 17 refuses that old name. I set `Asia/Kolkata` at the start of `main()`. You will probably hit the same thing in your tests, since tests don't run `main()`.
- **Spring Boot 4 renamed some properties.** `server.error.include-message` is now `spring.web.error.include-message`. The old name is silently ignored, no warning.
- **New dependency not picked up.** After adding springdoc to `pom.xml`, the VS Code Run button still used the old classpath and Swagger gave 404. `mvn spring-boot:run` fixed it.
- **Connection refused** just means the database container isn't running. Run `docker compose up -d` first.

## Known gaps

- `ddl-auto=update` creates the tables. Fine for learning, a real project would use Flyway.
- No tests yet. That's your part of the swap.

## Round 2 — Asif, 27 December

The original checklist above describes the incoming handover. The lookup, paginated customer invoices, final status changes and error advice are now implemented. See README for the request format. The inherited endpoints have Mockito, MockMvc and PostgreSQL coverage.

For the peer exchange, Khaiser should test the new routes, including unknown IDs, empty pages, customer isolation, page limits, repeated decisions, conflicting status changes and validation error fields. Confirm whether PAID and CANCELLED should remain final.

Two inherited precision limits merit a follow-up. The request accepts more fractional tax-rate digits than the database stores. Also, adding tax to a maximum-size amount can exceed the total column precision.

## Round 2 review - Khaiser, 28 December

Branch `test/invoice-new-routes`, opened as a PR into `feature/invoice-management`. 50 tests, all passing.

- `pom.xml`: surefire runs tests with `-Duser.timezone=Asia/Kolkata`. Without it `InvoiceServiceApplicationTests` fails on Windows machines where Java reports `Asia/Calcutta`, because tests never run `main()`.
- `InvoiceStatusAndPagingTest` (Mockito, 13 tests): ISSUED to PAID or CANCELLED, repeating a decision, PAID and CANCELLED can't switch (409, status unchanged), unknown invoice 404, invalid paging 400 before any query, unknown customer 404, and the repository is asked for newest first with the requested page.
- `NewRoutesTest` (`@WebMvcTest`, 13 tests): invoice lookup JSON and 404, list defaults (page 0, size 10), page totals, non-numeric page 400, unknown customer 404, PATCH success, invalid or missing status 400 with the field message, 409 passed through with its message.
- `InvoiceStatusRaceTest` (Testcontainers, 1 test): 2 PAID and 2 CANCELLED sent at once. The winning decision gets two 200s, the other gets two 409s, and the stored status matches the winner.

## Round 4 draft — Invoice consumer (Asif)

Start with the [messaging walkthrough](README.md#project-4-draft--consume-orderplaced). The default app remains REST-only. The messaging profile uses the existing Order broker. It declares the inbound queue, topic binding and dead-letter queue. No changes are required to the Order source for this check.

- `OrderPlacedListener` checks the v1 payload and AMQP message ID before entering retries. `OrderInvoiceService.process` opens a fresh transaction per attempt. The processed event and invoice commit together. Replays of the same UUID are ignored.
- The invoice total now has 11 integer digits and two decimal places. The inherited HTTP tax-rate validation is unchanged.
- Verified with Java 21, PostgreSQL 17 and RabbitMQ 4. The broker tests cover replay, maximum totals, concurrent claims, invalid message IDs, unknown customers and rollback after a simulated serialization failure.
- Separately ran Order commit `ace48f2` and this app against an isolated broker and separate databases. Placing a 999.99 order at 18% created an ISSUED invoice for 1179.99. The processed row linked the event, order and invoice IDs. Start Invoice before placing orders while the upstream routing fix is pending.

### Round 4 draft update — InvoiceGenerated

- `OrderInvoiceService` stores the v1 event with the invoice in PostgreSQL. `InvoiceOutboxRelay` uses publisher confirmations and mandatory returns, retrying the same payload and UUID until routed. Delivery is at least once. Direct REST calls and receipts from before this change do not create events.
- Start Invoice and Audit on the same RabbitMQ virtual host before placing orders. Check both queue bindings and the Audit history. If no queue matches, the row stays pending and becomes eligible for retry after ten seconds. An unrelated matching queue can also produce a successful confirmation.
- Verified 57 tests on Java 21. In a separate live run with Order at `ace48f2` and Audit at `c787fcf`, the first order arrived before the Audit queue was bound. The relay recovered the original event after Audit started. The history API returned 1179.99, the expected IDs and ISSUED. Replaying that event left one matching record. A second order with Audit online produced a separate entry for 11.80.
- Remaining work includes the inherited Order tests and the upstream routing review. The three-service check covered messaging and persistence. Distributed tracing remains a separate handover task.

## Consumer tests - Khaiser, 30 December

Branch `test/order-placed-listener`, opened as a PR into `feature/order-placed-consumer`. 75 tests, all passing.

`OrderPlacedListenerTest` (Mockito, 18) checks `OrderPlacedListener` on its own: a valid event reaches `OrderInvoiceService.process` with every field, and an uppercase `message_id` still matches. Nine invalid payloads (version 2 or 1.0, wrong event type, missing order ID, customer 0, amount as text or with 3 decimals, tax rate above 100, blank description), broken JSON, a trailing second object, and a missing or different `message_id` are rejected without processing. A database error is retried and then succeeds after 3 attempts, a lasting one leaves the listener after 3 attempts, and an unknown customer leaves it after 1. Both go to `invoice-service.order-placed.dlq`.

## Tracing - Khaiser, 31 December

Branch `feature/tracing`.

- The Invoice outbox saves the current W3C `traceparent` with each row, and the relay resumes it around `rabbit.send`. The publish then belongs to the original trace instead of starting a new one on the scheduler thread. `OutboxTrace` holds the two helpers, and `opentelemetry-api` comes from Spring Boot's dependency management.
- Without the agent there is no trace: `traceparent` stays null and the relay behaves exactly as before.
- Every log line shows `[service,traceId,spanId]` through `logging.pattern.level`.
- `OutboxTraceTest` covers saving and resuming the trace.
- How to run all three services with the agent and Jaeger: see the Audit Service README, "Trace one order across all three services".
- After Asif's review: `OrderInvoiceService.process` logs one INFO line with the invoice, order and event IDs inside the consumer span, so the Invoice console has a line with the order's trace ID. No payload is logged.
