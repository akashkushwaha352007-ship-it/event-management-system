# Event Management System

A Java web application for a campus event programme. Hosts publish events and manage capacity. Students reserve a seat, view their bookings and cancel before an event starts. The app keeps a single seat available to just one participant even when two requests arrive together.

![Campus event board](docs/event-board.jpg)

## Run locally

Install a JDK (17 or newer) and Maven 3.9 or newer. From the directory containing `pom.xml`, run:

```sh
mvn clean package
java -jar target/event-management-system.jar
```

Open **http://127.0.0.1:8080**. The first build needs internet access for Maven dependencies. The packaged JAR includes Tomcat and H2 and runs offline. Stop it with Ctrl+C. To use a different port, run `java -Dems.port=8081 -jar target/event-management-system.jar`.

The app creates `data/events.mv.db` under the working directory and stores its temporary server files in `runtime/`. Start it again from the same directory to reopen the saved programme. The first launch adds three example events relative to the launch date. Create a local account to host your own event or book an example. The sample catalogue owner has no login password.

## Review 1 demonstration

1. Create an account, choose **Host an event**, and publish a future session with one seat. Event times use India Standard Time.
2. Open a private browser window, create a second account and reserve the seat. **My events** shows the confirmation. Refresh the host's board to see zero seats available.
3. Cancel from the participant's schedule. The seat reopens. As the host, edit the venue, then delete the event. The app preserves events with active bookings.
4. Sign out and open **My events**. The server redirects to sign-in. Sign in again to view the saved schedule.
5. Run `mvn test` to reproduce the duplicate-booking rollback and simultaneous last-seat tests.

## Review materials

| Review 1 criterion | Where to inspect it |
| --- | --- |
| Problem understanding and solution design (8) | [Requirements, architecture, ER diagram and booking sequence](docs/design.md) |
| Core Java concepts (10) | [Event and validation rules](src/main/java/campus/events/Event.java), [typed collections](src/main/java/campus/events/EventStore.java), [scheduled summary worker](src/main/java/campus/events/BoardSummary.java), [domain exceptions](src/main/java/campus/events/Problem.java) |
| Database integration using JDBC (8) | [Relational schema](src/main/resources/schema.sql), [transaction boundary](src/main/java/campus/events/Database.java), [CRUD and registration operations](src/main/java/campus/events/EventStore.java) |
| Servlets and web integration (7) | [HTTP routes, session and form handling](src/main/java/campus/events/Web.java), [end-to-end HTTP test](src/test/java/campus/events/WebTest.java) |

[Open the Review 1 presentation (PDF)](docs/Review-1.pdf) · [View the mobile layout](docs/mobile-board.jpg)

## Project structure

```text
pom.xml                         Maven build and dependency versions
src/main/java/campus/events/    Application, servlet, views, models and JDBC services
src/main/resources/             Schema and responsive stylesheet
src/test/java/campus/events/    Database, concurrency and HTTP integration tests
docs/                           Design, screenshots and review presentation
```

**Stack:** Java 17 language level, Jakarta Servlet 6, embedded Apache Tomcat 10.1, H2 2.3, JDBC, HTML/CSS and JUnit 5. The local demo listens on the loopback interface. Each request uses its own connection. Card availability comes directly from the database. The board summary refreshes every 30 seconds and displays its snapshot time.
