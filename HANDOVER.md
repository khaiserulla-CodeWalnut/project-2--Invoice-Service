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
