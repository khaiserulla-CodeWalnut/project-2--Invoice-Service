# Invoice Service

A small Spring Boot service for creating customers and invoices. When you create an invoice, the service works out the tax and the total for you, so the client only sends the amount and the tax rate.

Data is stored in PostgreSQL, which runs in Docker. See [Round 2 scope](#assigned-round-2-work) for the handover, optional changes and decisions awaiting confirmation.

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

The original tax-rate validation allows more fractional digits than the database stores. Adding tax to a maximum-size invoice can also exceed the total column’s precision. See [handover notes](HANDOVER.md) for follow-up.
