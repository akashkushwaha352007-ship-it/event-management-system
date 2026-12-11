# Review 1 solution design

## Problem and requirements

A campus programme can receive more reservations than a room can hold when organizers update a spreadsheet after students sign up. The system must associate each reservation with one person and one event. It must also keep a host's capacity change consistent with bookings already accepted.

| Actor | Requirement | Acceptance example |
| --- | --- | --- |
| Visitor | See upcoming events in date order, with venue, start time and seat availability. | A past session disappears from the public programme. |
| Member attending | Reserve or release one seat before the start time and see the result in a personal schedule. | A repeated booking leaves the seat count unchanged. |
| Member hosting | Publish, read, edit and remove owned events. The same member can attend another host's event. | A host can raise capacity. Reducing it below the number of bookings returns a conflict. |
| System | Keep bookings across restarts and isolate simultaneous updates. | Two requests for one remaining seat produce one registration. |

## Implementation plan

1. Model ownership and the many-to-many attendance relationship. Define uniqueness, time and capacity rules.
2. Initialize an embedded schema, implement parameterized JDBC operations and group seat changes into transactions.
3. Connect the servlet to the account and event services. Render accessible forms and a responsive programme.
4. Verify the booking race, data validation, authorization, session lifecycle and the executable JAR.

## Request architecture

```mermaid
flowchart LR
    Browser["Browser and HTML forms"] -->|GET or POST| Web["Web servlet on Tomcat"]
    Web -->|verify identity| Accounts
    Web -->|event or booking| EventStore
    Accounts --> Database
    EventStore --> Database
    Database -->|JDBC| H2[("H2 file")]
    BoardSummary["Scheduled summary worker"] --> Database
    BoardSummary -->|immutable snapshot| Web
    Web --> Pages["HTML views"]
    Pages --> Browser
```

## Relational design

```mermaid
erDiagram
    ACCOUNTS ||--o{ EVENTS : hosts
    ACCOUNTS ||--o{ REGISTRATIONS : makes
    EVENTS ||--o{ REGISTRATIONS : receives
    ACCOUNTS {
        bigint id PK
        varchar name
        varchar email UK
        varchar password_hash
    }
    EVENTS {
        bigint id PK
        bigint owner_id FK
        varchar title
        varchar venue
        timestamp starts_at
        int capacity
        int booked
    }
    REGISTRATIONS {
        bigint event_id PK,FK
        bigint account_id PK,FK
        timestamp created_at
    }
```

The composite registration key prevents duplicate attendance. The event row stores the number of reservations. Every mutation must preserve `booked = COUNT(registrations for this event)` and `0 <= booked <= capacity`. Foreign keys retain valid owners and event references.

## Booking transaction

```mermaid
sequenceDiagram
    participant P as Participant
    participant W as Web servlet
    participant S as EventStore
    participant D as H2
    P->>W: POST /reserve with event ID and form token
    W->>S: reserve(event ID, session member ID)
    S->>D: Begin transaction and lock event row FOR UPDATE
    alt Upcoming event with a free seat and a different host
        S->>D: Increment booked and insert registration
        alt Unique participant and event
            S->>D: Commit both writes
            W-->>P: 303 redirect to My events
        else Duplicate registration
            S->>D: Roll back both writes
            W-->>P: 409 conflict
        end
    else Event unavailable
        S->>D: Roll back and release lock
        W-->>P: 409 conflict
    end
```

Cancellation deletes the member's registration and decrements the counter in one transaction. Booking, cancellation, edits and deletion acquire the same event lock. Independent events can be updated separately. A dedicated executor refreshes upcoming-event totals every 30 seconds. Its volatile immutable snapshot is shared with servlet request threads and the executor shuts down with the servlet.

## HTTP and session contract

| Method and route | Result |
| --- | --- |
| GET / | Public upcoming programme |
| GET /mine | Member's hosted events and bookings, including past events |
| GET, POST /signup and /login | Render form, validate credentials and rotate session ID on success |
| POST /logout | Invalidate session and redirect to the programme |
| GET, POST /new and /edit | Render publication or edit form and save authorized changes |
| GET, POST /remove | Show confirmation and delete an owned event with zero bookings |
| POST /reserve and /cancel | Confirm or release the signed-in member's seat |

The servlet reads identity from `HttpSession`. A per-session token protects every mutation. Successful writes redirect with HTTP 303 to avoid browser resubmission. Invalid data returns 400, a failed sign-in returns 401, unauthorized edits return 403, unknown events return 404 and booking conflicts return 409. Sessions expire after 30 minutes of inactivity. Passwords use salted PBKDF2-HMAC-SHA256. The views escape user-provided text.

## Interface and scope

The desktop board groups date, venue, host, seats and the relevant action on one row. At widths of 650 pixels or less the action moves beneath the event details. Form controls have visible labels and keyboard focus indicators. The public board hides past events and the personal schedule retains them. Version 1 supports one free seat per member per event and runs on a single local application server.

## Engineering references

- [Apache Tomcat embedded server API](https://tomcat.apache.org/tomcat-10.1-doc/api/org/apache/catalina/startup/Tomcat.html)
- [H2 JDBC database features](https://h2database.com/html/features.html)
