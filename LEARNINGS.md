# Learnings - Project 2: Invoice Service

## What I built

A Spring Boot service with 3 APIs: create customer, get customer, create invoice. The invoice tax and total are worked out by the service. PostgreSQL runs in Docker, and I tested everything through Swagger.

## How a request flows

```
Client -> Controller -> Service -> Repository -> DB
         (request DTO)   (entity)
Client <- Controller <- Service <- Repository <- DB
         (response DTO)  (entity)
```

- Controller = receives the HTTP request, no business logic (like ConsoleMenu in Project 1)
- Service = the rules (duplicate email check, tax calculation)
- Repository = talks to the database. Older code calls this layer DAO, same job.
- Entities stay inside the app. DTOs are what goes in and out of the API.

## REST basics

- POST = create (201), GET = read (200), PUT = update, DELETE = delete. This is CRUD.
- 400 = bad input, 404 = not found, 409 = conflict (duplicate), 500 = server bug
- URLs name things (`/customers/1`), the method says what to do

## JPA

- JPA is a standard for mapping Java classes to database tables. Hibernate is the library that actually does it. It's added as a dependency, not part of Java itself.
- `@Entity` = this class is a table. `@Id` + `@GeneratedValue` = the database picks the id.
- `@ManyToOne` on Invoice -> the `invoices` table gets a `customer_id` column pointing to `customers.id`. JPA does the join for me.
- `id` is `Long`, not `long`, because a new object has no id yet (null). `save()` uses that to decide INSERT or UPDATE.
- JPA needs an empty constructor: it creates an empty object first, then fills the fields from the row. I made it `protected` so my own code doesn't use it.
- `EnumType.STRING` stores `"PAID"` instead of a number. With the default (numbers), reordering the enum would silently change every stored status.
- `ddl-auto=update` creates and changes tables (DDL). CRUD is DML and happens when the repository is called.
- `show-sql=true` prints every SQL statement Hibernate runs. Very useful while learning.

## Repositories

- `interface CustomerRepository extends JpaRepository<Customer, Long>` with no code inside gives me save, findById, findAll, deleteById, count...
- `<Customer, Long>` = which entity, and the type of its id
- Spring generates the class at startup, in memory. There is no .java file for it. The real work is done by `SimpleJpaRepository`.
- Methods are built from the name: `existsByEmail(email)` became `select ... where email = ? fetch first rows only`. I never wrote that SQL.
- An interface `extends` another interface. A class `implements` one. I write extends, Spring's generated class does implements.

## DTOs and records

- The request DTO only has what the client is allowed to decide. `CreateInvoiceRequest` has customerId, description, amount, taxRate. Tax, total, status and date are decided by the server, so the client can't send a fake total or mark it PAID.
- I first put all the response fields in the request DTO. That's exactly the problem DTOs are meant to stop.
- Returning the entity directly would expose every field, tie the API to the database, and can cause infinite JSON loops with two-way relationships.
- Records are short immutable classes: one line gives fields, constructor, getters (`email()` not `getEmail()`), equals, toString. Good for DTOs. Entities have to be classes because JPA needs the empty constructor and settable fields.

## Dependency injection

- In Project 1, Main created the repository and passed it into the service.
- Now I mark the class `@Service`, ask for the repository in the constructor, and Spring creates both and passes it in. I never write `new` for services or repositories.

## Money with BigDecimal

- `*`, `/`, `+` don't work on BigDecimal. Use `multiply`, `divide(x, 2, RoundingMode.HALF_UP)`, `add`.
- `divide` without a scale crashes if the result never ends (like dividing by 3). Always give the rounding.
- Use `new BigDecimal("100")` with a string, not a double.
- 999.99 at 18% = 179.9982 -> rounded to 180.00, total 1179.99

## Validation

- Annotations on the request DTO: `@NotBlank`, `@Email`, `@Size`, `@NotNull`, `@Positive`, `@Digits`, `@DecimalMin`, `@DecimalMax`
- `@Valid` in the controller turns them on. Without it the rules are ignored.
- `@NotNull` only blocks missing values. `@NotBlank` also blocks `""` and spaces.
- `@Positive`, `@DecimalMin` etc. skip null values, so a required number needs `@NotNull` too.
- Bad input never reaches the service, Spring returns 400 first.

## Errors

- `@ResponseStatus(HttpStatus.NOT_FOUND)` goes on the exception **class**, not the constructor (it won't compile on a constructor).
- `@ResponseStatus` on a controller method changes the success code, e.g. 201 for create.

## Problems I hit and how I fixed them

- **Port 5432 already used** by another Postgres container -> mapped `5433:5432` in compose.yaml. The app connects to 5433 because it runs on my laptop, the laptop side of the mapping.
- **`invalid value for parameter "TimeZone": "Asia/Calcutta"`** -> Java on Windows uses the old name, PostgreSQL 17 rejects it. Fixed with `TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"))` in `main()`.
- **Connection refused** -> the database container wasn't running after a restart. Start Rancher Desktop, then `docker compose up -d`, then the app.
- **Reading long errors** -> scroll to the last `Caused by:`, that's the real reason. Everything after it is a knock-on effect.
- **Error message missing from responses** -> Spring Boot 4 renamed `server.error.include-message` to `spring.web.error.include-message`. The old name is ignored with no warning. Most tutorials are still for Spring Boot 3.
- **Swagger 404 after adding the dependency** -> the VS Code Run button used the old classpath. `mvn spring-boot:run` picks up new dependencies.
- **springdoc version** has to match Spring Boot: 3.x for Spring Boot 4, 2.x for Spring Boot 3.
- **Wrong constructor argument order** -> four BigDecimal parameters in a row, so the compiler can't catch a swap. Ctrl+Shift+Space shows parameter names.
- **Autocomplete suggestions** sometimes invent method names. Check against the real code.
- **Git:** `git commit` needs `-m "message"`. Push only works after the first commit (add -> commit -> push). For multiple GitHub accounts, put the username in the remote URL.

## Docker

- Image = the template, container = a running copy of it
- Port mapping `5433:5432` = laptop port : container port
- Volume = data survives when the container stops
- `docker compose up -d` to start, `docker compose stop` to stop, `docker ps` to check

## One line to remember

@Entity = table · JpaRepository = Spring writes the database code · method name = query · DTO = what the API accepts and returns · @Valid = check before the service runs

## 27 December — Asif

- Mocking a repository isolates tax arithmetic. A half-cent case distinguishes HALF_UP from rounding down.
- MockMvc verifies JSON binding and HTTP responses. Testcontainers also exercises PostgreSQL foreign keys, generated IDs and numeric columns.
- Database pagination needs a consistent order. Sorting by the unique invoice ID avoids ties when several invoices share an issue date.
- A status check and a later save can race. The status update reads the row under a write lock and commits within one transaction.

## 28 December - Khaiser, testing Asif's new routes

- `@SpringBootTest` starts the app without calling `main()`. My Asia/Kolkata fix in `main()` never ran in tests, so the PostgreSQL test failed on my machine with `invalid value for parameter "TimeZone": "Asia/Calcutta"` but passed on Asif's.
- A `static {}` block didn't help either. Spring reads the application class without initialising it, and the database connection opens first. Setting `-Duser.timezone=Asia/Kolkata` in the surefire `argLine` fixes it for every test.
- A plugin is a tool Maven runs during the build (surefire runs the tests). A library is code my code calls (Mockito, JUnit). Plugins go in `<build><plugins>`, libraries in `<dependencies>`.
- Mockito is its own library, not part of Spring. It comes in through `spring-boot-starter-test` with JUnit, MockMvc and JsonPath, test scope only.
- `mock()` is for plain unit tests with no Spring. `@MockitoBean` puts a mock into the Spring context, so `@WebMvcTest` controllers get a fake service.
- A mock returns null, 0, false or empty for anything not stubbed.
- `@EnumSource(names = ...)` runs a test once per enum value.
- `ArgumentCaptor` grabs the argument a mock was called with. It showed the service really asks the repository for newest first, page 2, size 5.
- `verifyNoInteractions` proves bad input is rejected before the service or the database is touched.
- Testing each layer on its own: the service test checks when a 409 is thrown, and the controller test checks that a 409 from the service reaches the client as a 409 with the message.
- With 2 PAID and 2 CANCELLED sent at once, the winner's two requests get 200 (a repeat is allowed) and the other two get 409. Comparing the whole list of statuses against the stored status checks all four in one assert.

## 30 December 2026 — Asif, consuming OrderPlaced

- A retry can deliver the same order twice. I check the envelope message ID against the event UUID and claim that UUID in `processed_orders`. The claim, invoice and outgoing event are written in one PostgreSQL transaction. If the outbox insert fails, the claim rolls back so the next attempt can still succeed.
- The relay publishes the saved InvoiceGenerated event. A missing binding leaves it pending. I tested restoring the binding and retrying. A crash after delivery but before marking the row published can still cause a repeat, so the outgoing UUID must stay stable.
- Malformed events and unknown customers go to `invoice-service.order-placed.dlq`. Database failures get two retries after the initial attempt. Keeping invalid input out of the retry loop makes the queue useful for investigating failures.
- My local rehearsal created one invoice from Order. The history endpoint and Audit both returned ISSUED and 1179.99. I checked the downstream record because a broker confirmation alone cannot prove it reached MongoDB.

## 30 December - Khaiser, consumer tests

- Only exceptions listed in the retry policy are retried. An unknown customer fails the same way every time, so it goes straight to the DLQ.
- With `default-requeue-rejected=false` and a dead-letter exchange on the queue, anything that leaves the listener ends up in the DLQ instead of being requeued.
- A Spring profile (`messaging`) keeps the RabbitMQ beans out of the plain REST app.
- Claiming the event ID with `INSERT ... ON CONFLICT DO NOTHING` in the same transaction as the invoice gives one invoice per event, and a rollback releases the claim.
- `FOR UPDATE SKIP LOCKED` with a short lease lets several relay instances share one outbox table without sending the same row twice.

## 31 December - Khaiser, tracing

- The outbox delay breaks a trace: the relay runs on a scheduler thread with no request context. Saving `traceparent` with the row and resuming it around the send joins the publish back to the original trace.
- `W3CTraceContextPropagator` turns the current trace into a `traceparent` string and back. The OpenTelemetry API is a thin layer; the agent provides the implementation at runtime.
- A `Scope` from `makeCurrent()` must be closed, so try-with-resources keeps the resumed trace from leaking into the next row.
- A log pattern with `%X{trace_id}` only decorates lines that are written. A service that logs nothing on success has nothing to match in its console, so each consumer needs one success line inside its span.
