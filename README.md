# Invoice Service

A small Spring Boot service for creating customers and invoices. When you create an invoice, the service works out the tax and the total for you, so the client only sends the amount and the tax rate.

Data is stored in PostgreSQL, which runs in Docker. See [Round 2 scope](#assigned-round-2-work) for the handover, optional changes and decisions awaiting confirmation.

## Project 4 draft — consume OrderPlaced

The default REST workflow below still runs without RabbitMQ. Enable the `messaging` profile to process [OrderPlaced v1](https://github.com/khaiserulla-CodeWalnut/project-4-order-service/blob/ace48f2067d51f8eedfd23f226e8f40510121a3c/EVENTS.md). Each new order-driven invoice also produces an `InvoiceGenerated` v1 event for Audit. Direct REST invoice creation has no order ID and does not publish an order event.

### Run against the Order broker

1. Start the Order project's RabbitMQ and PostgreSQL services. Use a broker account that can declare and bind queues on the same virtual host as Order. Use synthetic data.
2. For Docker Desktop set `SPRING_RABBITMQ_USERNAME` and `SPRING_RABBITMQ_PASSWORD` in your shell or the ignored local `.env`. The override connects to `host.docker.internal:5672`. Override `SPRING_RABBITMQ_HOST` and `SPRING_RABBITMQ_PORT` if needed.
3. From Invoice run `docker compose -f compose.yaml -f compose.messaging.yaml up --build -d`. For a host Maven run, start only Invoice PostgreSQL, export the broker settings in your shell, use localhost as the host and run `SPRING_PROFILES_ACTIVE=messaging mvn spring-boot:run`.
4. **Before placing an order**, check the RabbitMQ dashboard for one active Invoice consumer and a binding from topic exchange `orders` to `invoice-service.order-placed` with routing key `order.placed`. The reviewed Order relay can mark an unroutable event as published. Start the Order API after the binding exists.
5. Start [Audit in shared-broker mode](https://github.com/shaikasifasiii/audit-service/blob/c787fcf/README.md#share-a-rabbitmq-broker-on-docker-desktop). Verify that `audit.invoice-generated` is bound to the durable topic exchange `invoices` with key `invoice.generated` on the same virtual host. Audit owns this binding.
6. Create a customer in Invoice and use the returned ID in the Order request. Replace both occurrences of 1 with that ID.

```sh
curl -i http://localhost:8080/customers -H 'Content-Type: application/json' \
  -d '{"name":"Mira","email":"mira@example.com"}'
curl -i http://localhost:8081/orders -H 'Content-Type: application/json' \
  -d '{"customerId":1,"description":"Mobile","amount":999.99,"taxRate":18}'
curl 'http://localhost:8080/customers/1/invoices?page=0&size=10'
```

Order returns 201 before asynchronous processing finishes. Refresh the last request after the relay runs. Expect an ISSUED invoice with 180.00 tax and a total of 1179.99.

Use the actual order ID from the POST response in `GET http://localhost:8085/api/audits/orders/{orderId}`. Look for the matching invoice ID, total 1179.99 and status ISSUED. The history API returns order and invoice IDs as strings.

### InvoiceGenerated delivery

The same PostgreSQL transaction writes the invoice, its processed-order link and one `invoice_outbox` row. The payload captures the original invoice status and total, a UTC timestamp, a new event UUID and the order, invoice and customer IDs. It never includes customer names or emails. The source UUID ties the row to the incoming event. Existing processed orders from before this update are not backfilled.

The relay polls every second and claims up to 25 events per run. A short database claim defers each retry for ten seconds. It publishes persistent JSON with the event UUID as `message_id`. It waits up to five seconds for a positive publisher confirmation and checks for a mandatory return before setting `published_at`. A timeout, negative confirmation, unroutable return or broker failure leaves the record pending. The same UUID and payload are reused after a crash or retry. Audit deduplicates by UUID.

RabbitMQ confirms routing to at least one matching queue. Confirm Audit delivery separately through its history endpoint, especially when multiple queues bind the same key. A successful broker send followed by a database failure can result in another delivery. Published rows are retained. To inspect delivery in the Invoice database:

```sql
SELECT p.order_id, p.invoice_id, o.event_id, o.next_attempt_at, o.published_at
FROM invoice_outbox o JOIN processed_orders p ON p.event_id = o.source_event_id
ORDER BY p.order_id DESC;
```

### Delivery guarantees and failure checks

- A JSON message must carry a RabbitMQ `message_id` matching the payload UUID. The listener reads the raw body without a Java type header. It checks the event version, customer and order IDs, timestamp and invoice fields.
- The consumer inserts the event UUID into `processed_orders`, creates the invoice using the existing service, then records its invoice ID in one transaction. PostgreSQL serializes duplicate claims. Only successful transactions retain a claim. Deduplication is by event ID, so the publisher must reuse the UUID on retries. These records are retained indefinitely.
- For new receipts, PostgreSQL stores a SHA-256 hash of the normalized OrderPlaced v1 fields. An identical replay stays quiet. If the same UUID arrives with changed content, Invoice logs a warning with the UUID only and keeps the original invoice and outbox event. The messaging startup script adds a nullable `payload_hash` column to existing databases. For older receipts only a different order ID can be detected.
- Unknown customers, malformed events and mismatched IDs go directly to `invoice-service.order-placed.dlq`. Database and transaction failures get two retries after the initial attempt. After exhaustion the message goes to the same queue. To replay after correcting an underlying problem, keep the original event and message ID.
- A valid maximum amount at 100% tax totals 19,999,999,999.98. The total column now uses NUMERIC(13,2). This project uses Hibernate schema update, which can widen an existing column at startup. The messaging profile also creates the receipt table via `processed-orders.sql`.
- Run `mvn -Dtest=OrderMessagingIntegrationTest test` with Docker for the nine broker/database checks. They use disposable containers and v1 messages. They also check rollback when the outbox insert fails and retry after binding a previously missing queue. The separate three-service walkthrough above exercises the real Order publisher and Audit consumer.

## Run with Docker Compose

1. Start Docker Desktop or Rancher Desktop with Compose.
2. From this directory run `docker compose up --build -d`. Check `docker compose logs app` for startup.
3. Open [Swagger UI](http://localhost:8080/swagger-ui.html). Set `INVOICE_PORT` before starting to change the host port.
4. Create a customer, then use the returned ID to create an invoice and try the requests below.
5. Run `docker compose down` to stop. Records remain in the PostgreSQL volume.

## Run locally with Java 21 and Maven

Run `docker compose stop app`, then `docker compose up -d --wait postgres` and `mvn spring-boot:run`. Maven connects to localhost port 5433. The container uses postgres port 5432 internally.

Run `mvn test` with Docker running. The integration test creates a disposable PostgreSQL 17 instance independent of Compose. The Docker image packages only application sources. Run the Maven suite separately.

## Endpoints

| Method | URL | What it does |
|---|---|---|
| POST | `/customers` | Create a customer (201). Returns 409 if the email is already used. |
| GET | `/customers/{id}` | Get one customer. Returns 404 if it doesn't exist. |
| POST | `/invoices` | Create an invoice for a customer (201). Tax and total are calculated by the service. |
| GET | `/invoices/{id}` | Fetch one invoice, or 404 for a missing ID. |
| GET | `/customers/{id}/invoices?page=0&size=10` | Newest IDs first. An existing customer with no invoices gets an empty page. |
| PATCH | `/invoices/{id}/status` | Send `{"status":"PAID"}` or `{"status":"CANCELLED"}`. |

Example customer request

```json
{"name":"Mira Rao","email":"mira@example.com"}
```

Example invoice request
```json
{ "customerId": 1, "description": "Laptop", "amount": 1000.00, "taxRate": 18.00 }
```
gives back `taxAmount` 180.00 and `totalAmount` 1180.00, with status `ISSUED` and today's date.

Bad input (blank description, negative amount, tax rate over 100, etc.) returns 400 with the failing fields.

## How the code is organised

```
controller   -> receives the HTTP requests
service      -> business logic (duplicate email check, tax calculation)
repository   -> Spring Data JPA interfaces, no SQL written by hand
model        -> JPA entities: Customer, Invoice, InvoiceStatus
dto          -> request and response records used by the API
exception    -> CustomerNotFoundException (404), DuplicateEmailException (409)
```

Tax is `amount x taxRate / 100`, rounded to 2 decimals (HALF_UP). All money fields use `BigDecimal`.

## Config

Database username and password default to `invoice` / `invoice` (local only). When running with Maven, `DB_USERNAME` and `DB_PASSWORD` override the application credentials. The Compose database uses the local defaults.

## Example requests

Create a customer and invoice first, then substitute the returned IDs in the commands below. The PATCH command marks the invoice as paid.

For validation errors, read the field names in `fields`. Other handled errors include a `detail` message and HTTP status. For example, a negative amount returns HTTP 400.

```sh
curl http://localhost:8080/invoices/1
curl 'http://localhost:8080/customers/1/invoices?page=0&size=5'
curl -X PATCH http://localhost:8080/invoices/1/status -H 'Content-Type: application/json' -d '{"status":"PAID"}'
```

## Assigned Round 2 work

Khaiser built customer creation, customer lookup and invoice creation in Round 1. Asif’s handover covered three tasks.

- **Test the original routes.** Use Mockito for service rules, MockMvc for HTTP and JSON behavior, and PostgreSQL 17 for the end-to-end persistence check. The two new `pom.xml` dependencies, `testcontainers-junit-jupiter` and `testcontainers-postgresql`, are test-scoped. They let JUnit manage a disposable database independent of Compose.
- **Extend the invoice API.** Retrieve an invoice by ID, list a customer’s invoices with pagination, and allow updates to PAID or CANCELLED.
- **Centralize errors.** Return concise validation details and consistent HTTP errors through `ApiErrors` using `@RestControllerAdvice`.

The project-wide documentation updates cover setup and examples in `README.md`, remaining checks in `HANDOVER.md`, and implementation lessons in `LEARNINGS.md`.

## Additional changes beyond the assigned scope

The handover already supported running PostgreSQL in Docker and starting Java with Maven. The optional changes below support one-command startup and address implementation details left open by the assignment.

| Change | Reason and effect |
| --- | --- |
| `compose.yaml` | Adds an API service and a PostgreSQL readiness check. Both published ports bind to loopback for local use. `INVOICE_PORT` changes the host API port, which defaults to 8080. The app container connects to `postgres:5432`. Maven uses `localhost:5433`. |
| `Dockerfile` | Builds with Maven and JDK 21, caches Maven downloads and runs the JAR as a non-root user on a Java 21 runtime. |
| `.dockerignore` | Limits the build context to `pom.xml` and `src/main`. Local build output, Git metadata and test sources stay outside the image build. Run `mvn test` separately. |
| `application.properties` | Removes the two `spring.web.error` settings that always included messages and binding errors. The advice supplies the intended client-facing details. Errors outside the advice now use Spring defaults. |
| Status update locking | `InvoiceRepository.findForUpdate` takes a pessimistic write lock inside `InvoiceService.updateStatus`’s transaction. A competing update to the same row waits until the transaction completes, which can increase latency under contention. |

## Decisions for peer confirmation

| Decision | Current behavior | Why it matters |
| --- | --- | --- |
| Status transitions | ISSUED can become PAID or CANCELLED. Repeating the same decision returns 200. Switching between final states returns 409. | Retries are safe, but reversing a decision would require a separate business rule. |
| Pagination | Zero-based pages default to 10 results and accept sizes 1–100. Results sort by descending ID. Negative pages, invalid sizes and offsets above 2,147,483,647 return 400. | The cap bounds response size. Unique IDs keep the ordering deterministic when issue dates match. |

## Verification

**23 tests passed on JDK 21 before and after the extension. No failures, errors or skips.** Automated coverage here targets the inherited APIs.

| Suite | Cases | Coverage |
| --- | ---: | --- |
| CustomerServiceTest | 4 | Generated ID, duplicate email, successful and missing customer lookups |
| InvoiceServiceTest | 6 | HALF_UP rounding, 0% and 100% rates, missing customer and no unintended save |
| OriginalRoutesTest | 12 | MockMvc JSON responses, validation and HTTP 200, 201, 400, 404 and 409 |
| InvoiceServiceApplicationTests | 1 | Create and fetch a customer, create an invoice and read the saved amounts and customer relationship from PostgreSQL |

Manual Compose checks covered all three new routes. An amount of 999.99 at 18% produced 180.00 tax and 1179.99 total. With two invoices, page 1 at size 1 returned the older invoice. Repeating PAID succeeded, switching it to CANCELLED returned 409, and a fresh lookup confirmed PAID persisted.

Khaiser’s peer tests for the three new routes are pending. Check customer isolation, unknown IDs, pagination limits, status retries, simultaneous decisions and error fields.

## Known limits

The original tax-rate validation allows more fractional digits than the database stores. The Project 4 change widens the total column to accommodate tax on maximum-size invoices. See [handover notes](HANDOVER.md) for follow-up.
