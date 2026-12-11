package campus.events;

import java.sql.*;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

final class EventStore {
    private final Database db;
    private static final String VIEW = """
        SELECT e.*, a.name AS host,
               EXISTS(SELECT 1 FROM registrations r WHERE r.event_id=e.id AND r.account_id=?) AS registered
        FROM events e JOIN accounts a ON a.id=e.owner_id
        """;

    EventStore(Database db) { this.db = db; }

    List<Event> list(long actor, boolean mine) throws SQLException {
        String filter = mine ? """
                WHERE e.owner_id=? OR EXISTS(SELECT 1 FROM registrations r WHERE r.event_id=e.id AND r.account_id=?)
                """ : "WHERE e.starts_at>?";
        try (var c = db.open(); var p = c.prepareStatement(VIEW + filter + " ORDER BY e.starts_at,e.id")) {
            p.setLong(1, actor);
            if (mine) {
                p.setLong(2, actor);
                p.setLong(3, actor);
            } else {
                p.setObject(2, Event.now());
            }
            List<Event> events = new ArrayList<>();
            try (var rows = p.executeQuery()) {
                while (rows.next()) events.add(read(rows));
            }
            return List.copyOf(events);
        }
    }

    Event get(long id, long actor) throws SQLException {
        try (var c = db.open(); var p = c.prepareStatement(VIEW + "WHERE e.id=?")) {
            p.setLong(1, actor);
            p.setLong(2, id);
            try (var row = p.executeQuery()) {
                if (!row.next()) throw missing();
                return read(row);
            }
        }
    }

    private static Event read(ResultSet row) throws SQLException {
        var details = new Event.Details(row.getString("title"), row.getString("venue"),
                row.getObject("starts_at", LocalDateTime.class), row.getInt("capacity"));
        return new Event(row.getLong("id"), row.getLong("owner_id"), row.getString("host"),
                details, row.getInt("booked"), row.getBoolean("registered"));
    }

    private static Problem missing() { return new Problem(404, "This event could not be found."); }

    long create(long actor, Event.Details details) throws SQLException {
        details.checkForPublication();
        return db.transaction(c -> insert(c, actor, details));
    }

    static long insert(Connection c, long actor, Event.Details details) throws SQLException {
        try (var p = c.prepareStatement(
                "INSERT INTO events(title,venue,starts_at,capacity,owner_id) VALUES (?,?,?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
            bindDetails(p, details);
            p.setLong(5, actor);
            p.executeUpdate();
            try (var keys = p.getGeneratedKeys()) { keys.next(); return keys.getLong(1); }
        }
    }

    private static void bindDetails(PreparedStatement p, Event.Details details) throws SQLException {
        p.setString(1, details.title());
        p.setString(2, details.venue());
        p.setObject(3, details.start());
        p.setInt(4, details.capacity());
    }

    // All writers take this event-row lock first, including the host editing the capacity.
    private static Event lock(Connection c, long id) throws SQLException {
        try (var p = c.prepareStatement("SELECT e.*, '' AS host, FALSE AS registered FROM events e WHERE id=? FOR UPDATE")) {
            p.setLong(1, id);
            try (var row = p.executeQuery()) {
                if (!row.next()) throw missing();
                return read(row);
            }
        }
    }

    void edit(long id, long actor, Event.Details details) throws SQLException {
        db.transaction(c -> {
            Event event = lock(c, id);
            event.requireOwner(actor);
            event.requireUpcoming();
            details.checkForPublication();
            if (details.capacity() < event.booked()) throw new Problem(409, "Capacity must cover all existing bookings.");
            try (var p = c.prepareStatement("UPDATE events SET title=?,venue=?,starts_at=?,capacity=? WHERE id=?")) {
                bindDetails(p, details);
                p.setLong(5, id);
                p.executeUpdate();
            }
            return null;
        });
    }

    void delete(long id, long actor) throws SQLException {
        db.transaction(c -> {
            Event event = lock(c, id);
            event.requireOwner(actor);
            if (event.booked() > 0) throw new Problem(409, "An event with confirmed bookings must be kept.");
            try (var p = c.prepareStatement("DELETE FROM events WHERE id=?")) {
                p.setLong(1, id);
                p.executeUpdate();
            }
            return null;
        });
    }

    void reserve(long id, long actor) throws SQLException {
        db.transaction(c -> {
            Event event = lock(c, id);
            event.requireUpcoming();
            if (event.ownerId() == actor) throw new Problem(409, "You already host this event.");
            if (event.seatsLeft() == 0) throw new Problem(409, "All seats are booked.");
            adjustSeats(c, id, 1);
            try (var p = c.prepareStatement("INSERT INTO registrations(event_id,account_id) VALUES(?,?)")) {
                p.setLong(1, id);
                p.setLong(2, actor);
                p.executeUpdate();
            } catch (SQLException e) {
                // The surrounding transaction also rolls back the increment on a duplicate.
                if ("23505".equals(e.getSQLState())) throw new Problem(409, "You already have a seat.");
                throw e;
            }
            return null;
        });
    }

    void cancel(long id, long actor) throws SQLException {
        db.transaction(c -> {
            lock(c, id).requireUpcoming();
            try (var p = c.prepareStatement("DELETE FROM registrations WHERE event_id=? AND account_id=?")) {
                p.setLong(1, id);
                p.setLong(2, actor);
                if (p.executeUpdate() == 0) throw new Problem(409, "You have no booking for this event.");
            }
            adjustSeats(c, id, -1);
            return null;
        });
    }

    private static void adjustSeats(Connection c, long id, int delta) throws SQLException {
        try (var p = c.prepareStatement("UPDATE events SET booked=booked+? WHERE id=?")) {
            p.setInt(1, delta);
            p.setLong(2, id);
            p.executeUpdate();
        }
    }
}
