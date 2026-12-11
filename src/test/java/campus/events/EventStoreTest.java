package campus.events;

import org.junit.jupiter.api.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class EventStoreTest {
    Database db;
    EventStore events;
    long host, first, second;

    @BeforeEach void setup() throws Exception {
        db = new Database("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        db.initialize();
        events = new EventStore(db);
        Accounts accounts = new Accounts(db);
        host = accounts.signUp("Host", "host@example.test", "host-test-secret").id();
        first = accounts.signUp("First", "first@example.test", "first-test-secret").id();
        second = accounts.signUp("Second", "second@example.test", "second-test-secret").id();
    }

    Event.Details details(int capacity) {
        return new Event.Details("Studio session", "Lab 1", Event.now().plusDays(1), capacity);
    }

    @Test void duplicateRollsBackCounterAndCancellationReleasesSeat() throws Exception {
        long id = events.create(host, details(2));
        events.reserve(id, first);
        assertEquals(409, assertThrows(Problem.class, () -> events.reserve(id, first)).status);
        assertEquals(1, events.get(id, first).seatsLeft());
        assertEquals(1, events.list(first, true).size());
        events.cancel(id, first);
        assertEquals(2, events.get(id, first).seatsLeft());
        assertTrue(events.list(first, true).isEmpty());
        assertThrows(Problem.class, () -> events.cancel(id, first));
        assertEquals(0, events.get(id, first).booked());
    }

    @Test void twoRequestsForLastSeatProduceOneRegistration() throws Exception {
        long id = events.create(host, details(1));
        var ready = new CyclicBarrier(2);
        var pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (long user : List.of(first, second)) {
                results.add(pool.submit(() -> {
                    ready.await(5, TimeUnit.SECONDS);
                    try { events.reserve(id, user); return true; }
                    catch (Problem full) { assertEquals(409, full.status); return false; }
                }));
            }
            assertNotEquals(results.get(0).get(10, TimeUnit.SECONDS), results.get(1).get(10, TimeUnit.SECONDS));
            assertEquals(1, events.get(id, first).booked());
            assertNotEquals(events.get(id, first).registered(), events.get(id, second).registered());
        } finally { pool.shutdownNow(); }
    }

    @Test void hostCanEditAndDeleteWhileExistingBookingsAreProtected() throws Exception {
        long id = events.create(host, details(3));
        assertEquals(403, assertThrows(Problem.class, () -> events.edit(id, first, details(2))).status);
        assertEquals(403, assertThrows(Problem.class, () -> events.delete(id, first)).status);
        events.reserve(id, first);
        events.reserve(id, second);
        assertThrows(Problem.class, () -> events.edit(id, host, details(1)));
        assertThrows(Problem.class, () -> events.delete(id, host));
        events.edit(id, host, details(2));
        assertEquals(0, events.get(id, first).seatsLeft());
        events.cancel(id, first);
        events.cancel(id, second);
        events.delete(id, host);
        assertEquals(404, assertThrows(Problem.class, () -> events.get(id, host)).status);
    }

    @Test void invalidInputsAndPastEventsAreRejected() throws Exception {
        assertThrows(Problem.class, () -> events.create(host, details(0)));
        assertThrows(Problem.class, () -> events.create(host, new Event.Details("Past", "Lab", Event.now().minusHours(1), 10)));
        long id = events.create(host, details(1));
        assertThrows(Problem.class, () -> events.reserve(id, host));
        try (var c = db.open(); var p = c.prepareStatement("UPDATE events SET starts_at=? WHERE id=?")) {
            p.setObject(1, Event.now().minusMinutes(1));
            p.setLong(2, id);
            p.executeUpdate();
        }
        assertThrows(Problem.class, () -> events.reserve(id, first));
        assertTrue(events.list(first, false).stream().noneMatch(e -> e.id() == id));
    }

    @Test void reinitializingKeepsEditsAndDoesNotDuplicateSeedEvents() throws Exception {
        long id = events.create(host, details(6));
        db.initialize();
        assertEquals(4, events.list(0, false).size());
        assertEquals(6, events.get(id, host).seatsLeft());
    }
}
