# Invoice Service

A small Spring Boot service for creating customers and invoices. When you create an invoice, the service works out the tax and the total for you, so the client only sends the amount and the tax rate.

Data is stored in PostgreSQL, which runs in Docker.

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

Database username and password default to `invoice` / `invoice` (local only). You can override them with the `DB_USERNAME` and `DB_PASSWORD` environment variables.

## Round 2 behavior

Pages start at zero. Size defaults to 10 and accepts 1 through 100. The response contains `content`, `page`, `size`, `totalElements` and `totalPages`. Invalid parameters return 400. An unknown customer returns 404.

An invoice starts as ISSUED. Repeating the same final status succeeds. Switching between PAID and CANCELLED returns 409. A transaction locks the invoice row while a decision is made.

For validation errors, read the field names in `fields`. Other handled errors include a `detail` message and HTTP status. For example, a negative amount returns HTTP 400.

```sh
curl http://localhost:8080/invoices/1
curl 'http://localhost:8080/customers/1/invoices?page=0&size=5'
curl -X PATCH http://localhost:8080/invoices/1/status -H 'Content-Type: application/json' -d '{"status":"PAID"}'
```
