package campus.events;

import java.time.LocalDateTime;
import java.time.ZoneId;

record Event(long id, long ownerId, String host, Details details, int booked, boolean registered) {
    static LocalDateTime now() {
        return LocalDateTime.now(ZoneId.of("Asia/Kolkata"));
    }

    record Details(String title, String venue, LocalDateTime start, int capacity) {
        Details {
            title = Problem.required(title, "Event title", 100);
            venue = Problem.required(venue, "Venue", 100);
        }

        void checkForPublication() {
            if (start == null || !start.isAfter(now())) {
                throw new Problem(400, "Choose a future start time in India Standard Time.");
            }
            if (capacity < 1 || capacity > 10000) {
                throw new Problem(400, "Capacity must be between 1 and 10,000.");
            }
        }
    }

    int seatsLeft() {
        return details.capacity() - booked;
    }

    void requireOwner(long actor) {
        if (actor != ownerId) throw new Problem(403, "Only the event host can manage this event.");
    }

    void requireUpcoming() {
        if (!details.start().isAfter(now())) throw new Problem(409, "This event has already started.");
    }
}
