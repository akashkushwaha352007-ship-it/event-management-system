package campus.events;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.concurrent.*;
import java.util.logging.*;

/** Publishes one immutable snapshot so every reader sees counts from the same query. */
final class BoardSummary implements AutoCloseable {
    record Snapshot(int events, int seats, LocalDateTime updated) {}
    private final Database db;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "event-board-summary");
        thread.setDaemon(true);
        return thread;
    });
    private volatile Snapshot latest;

    BoardSummary(Database db) throws SQLException {
        this.db = db;
        refresh();
        worker.scheduleWithFixedDelay(() -> {
            try { refresh(); }
            catch (SQLException e) { Logger.getLogger(getClass().getName()).log(Level.WARNING, "Summary refresh failed", e); }
        }, 30, 30, TimeUnit.SECONDS);
    }

    private void refresh() throws SQLException {
        var now = Event.now();
        try (var c = db.open(); var p = c.prepareStatement(
                "SELECT COUNT(*),COALESCE(SUM(capacity-booked),0) FROM events WHERE starts_at>?")) {
            p.setObject(1, now);
            try (var row = p.executeQuery()) {
                row.next();
                latest = new Snapshot(row.getInt(1), row.getInt(2), now);
            }
        }
    }

    Snapshot latest() { return latest; }
    public void close() { worker.shutdownNow(); }
}
