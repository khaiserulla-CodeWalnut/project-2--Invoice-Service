The 3 questions

1. What do Customer and Long tell Spring?

Customer: which entity (which table) this repository works with
Long: the type of its ID field, so findById takes a Long

2. Where does the code come from, if the interface is empty?
When the app starts, Spring sees extends JpaRepository, and generates a class that implements your interface, with real database code inside save(), findById() and the rest. You saw this in the startup log: Found X JPA repository interfaces. That's Spring finding them so it can create them.

3. What query would Spring write for findByName(String name)?
Spring reads the method name: find + By + Name, meaning "find the rows where name equals the value passed in":

sql
SELECT * FROM customers WHERE name = ?

The same rule gives you existsByEmail ("is there a row with this email?") and findByEmailAndName (both fields must match). The name must use the field names from your entity, e.g. name and email.

One line to remember

@Entity = table · JpaRepository = Spring writes the save/find code · method name = query.

2. The real source code

In VS Code, press Ctrl+P, type #SimpleJpaRepository, and open it. You'll see Spring's actual save, findById and so on. The real code is longer than my version, but it's the same idea. (If it doesn't show up, Ctrl+Click on JpaRepository in your interface to open Spring's code from there.)

3. The SQL it generates

This is the most useful view. Because of show-sql=true, Hibernate prints every statement it runs:

Right now: scroll up in the app's console to the lines starting with Hibernate: create table customers .... That's the table code JPA generated from your @Entity classes.
In Step 8: when your service calls customerRepository.save(...), you'll see Hibernate: insert into customers ... appear live in the console.

DTOs (Data Transfer Objects)

A DTO is a small class that defines what the API accepts and what it returns. It's separate from your entity.

Model vs entity:

model is just the folder (package) name you chose. You could have called it entity or domain, and plenty of projects do.
An entity is a class marked @Entity: one that maps to a database table.

In your project, Customer and Invoice are entities and live in model. But InvoiceStatus is also in model, and it's not an entity: it has no @Entity and no table of its own. It's an enum stored inside the invoices table.

So when I say "entity", I mean Customer or Invoice.

Repository: ✅ yes, it talks to the database. One correction: your repository uses extends, not implements:
java
public interface CustomerRepository extends JpaRepository<Customer, Long>
An interface extends another interface: "CustomerRepository has everything JpaRepository has, plus existsByEmail".
A class implements an interface: "this class provides the actual code".

Here you write extends (interface to interface), and Spring's generated class does the implements, behind the scenes, when the app starts.

Package	Contains	Talks to
model	Entities (Customer, Invoice) + InvoiceStatus	Mapped to database tables
repository	Interfaces that extend JpaRepository	The database
dto	Records defining API input and output	The client (Swagger)

