# Invoice Service

A small Spring Boot service for creating customers and invoices. When you create an invoice, the service works out the tax and the total for you, so the client only sends the amount and the tax rate.

Data is stored in PostgreSQL, which runs in Docker.

## What you need

- JDK 21
- Maven
- Docker (I use Rancher Desktop with the dockerd engine)

## How to run

1. Start Docker / Rancher Desktop.
2. Start the database from this folder:
   ```
   docker compose up -d
   ```
3. Start the app:
   ```
   mvn spring-boot:run
   ```
4. Open Swagger: http://localhost:8080/swagger-ui.html

Note: the database runs on port **5433**, not the usual 5432, because 5432 was already taken on my machine. If you change it, update both `compose.yaml` and `application.properties`.

To stop the database: `docker compose stop`. The data is kept in a Docker volume, so it is still there next time.

## Endpoints

| Method | URL | What it does |
|---|---|---|
| POST | `/customers` | Create a customer (201). Returns 409 if the email is already used. |
| GET | `/customers/{id}` | Get one customer. Returns 404 if it doesn't exist. |
| POST | `/invoices` | Create an invoice for a customer (201). Tax and total are calculated by the service. |

Example invoice request:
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
