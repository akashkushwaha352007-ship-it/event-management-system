package campus.events;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

final class Pages {
    private Pages() {}
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd", Locale.ENGLISH);
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("EEE, h:mm a", Locale.ENGLISH);
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ENGLISH);

    static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static String csrf(String token) {
        return "<input type='hidden' name='csrf' value='" + escape(token) + "'>";
    }

    static String layout(String title, Accounts.Member member, String token, String notice, String body) {
        String navigation = member == null
                ? "<a href='/login'>Sign in</a><a class='button' href='/signup'>Create account</a>"
                : "<a href='/mine'>My events</a><a href='/new'>Host an event</a>" + action("/logout", "Sign out", token, 0);
        return """
            <!doctype html><html lang="en"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1"><title>%s · Event Management System</title>
            <link rel="stylesheet" href="/style.css"></head><body><header><div class="wrap top">
            <a href="/" class="wordmark"><span class="mark" aria-hidden="true">E</span>Event Management System</a>
            <nav aria-label="Main navigation"><a href="/">Browse</a>%s</nav></div></header>
            <main class="wrap">%s%s</main><footer class="wrap">Event Management System <span>All times in IST (UTC+05:30)</span></footer></body></html>
            """.formatted(escape(title), navigation, notice == null ? "" : "<p class='notice' role='status'>" + escape(notice) + "</p>", body);
    }

    static String board(List<Event> events, long actor, String token, BoardSummary.Snapshot summary, boolean mine) {
        var result = new StringBuilder();
        if (mine) {
            result.append("<div class='intro'><h1>My events</h1><p>Your bookings and the events you host.</p></div>");
        } else {
            result.append("""
                <section class="hero"><div><h1>Campus events</h1>
                <p>Find a session, reserve a seat or host your own event.</p></div>
                <aside aria-label="Campus summary"><strong>%d</strong> upcoming events<br><strong>%d</strong> open seats
                <small>Board totals as of %s IST</small></aside></section>
                """.formatted(summary.events(), summary.seats(), CLOCK.format(summary.updated())));
        }
        result.append("<section aria-label='Event list'><div class='section-title'><h2>")
              .append(mine ? "My schedule" : "Upcoming programme").append("</h2><span>")
              .append(events.size()).append(events.size() == 1 ? " event" : " events").append("</span></div>");
        if (events.isEmpty()) {
            result.append(mine ? "<p class='empty'>Your schedule is empty. <a href='/'>Browse events</a> or <a href='/new'>host an event</a>.</p>"
                    : "<p class='empty'>There are no upcoming events. <a href='/new'>Host an event</a>.</p>");
        }
        for (Event event : events) result.append(card(event, actor, token));
        return result.append("</section>").toString();
    }

    private static String card(Event e, long actor, String token) {
        var d = e.details();
        String controls;
        boolean upcoming = d.start().isAfter(Event.now());
        if (actor == e.ownerId()) {
            controls = "<span class='state'>Hosting</span>";
            if (upcoming) controls += "<a href='/edit?id=" + e.id() + "'>Edit event</a>";
            if (e.booked() == 0) controls += "<a href='/remove?id=" + e.id() + "'>Delete</a>";
        } else if (e.registered()) {
            controls = "<span class='state'>Seat confirmed</span>" + (upcoming ? action("/cancel", "Cancel booking", token, e.id()) : "");
        } else if (e.seatsLeft() == 0 || !upcoming) {
            controls = "<span class='state'>Booking closed</span>";
        } else {
            controls = actor == 0 ? "<a class='button' href='/login'>Sign in to book</a>" : action("/reserve", "Reserve a seat", token, e.id());
        }
        return """
            <article><time datetime="%s"><b>%s</b><span>%s</span></time>
            <div class="event-info"><h3>%s</h3><p>%s &nbsp;·&nbsp; %s IST</p><small>Hosted by %s</small></div>
            <div class="event-action"><strong>%d of %d seats available</strong><div class="actions">%s</div></div></article>
            """.formatted(d.start(), DAY.format(d.start()), MONTH.format(d.start()), escape(d.title()), escape(d.venue()),
                TIME.format(d.start()), escape(e.host()), e.seatsLeft(), d.capacity(), controls);
    }

    private static String action(String url, String text, String token, long id) {
        return "<form class='inline' method='post' action='" + url + "'>" + csrf(token)
                + "<input type='hidden' name='id' value='" + id + "'><button>" + text + "</button></form>";
    }

    static String auth(boolean signup, String token) {
        String heading = signup ? "Create an account" : "Sign in";
        return "<section class='formbox'><h1>" + heading + "</h1><form method='post' action='" + (signup ? "/signup" : "/login") + "'>"
                + csrf(token) + (signup ? "<label>Your name<input name='name' required maxlength='60' autocomplete='name'></label>" : "")
                + "<label>Email<input type='email' name='email' required maxlength='200' autocomplete='email'></label>"
                + "<label>Password" + (signup ? " (8–128 characters)" : "") + "<input type='password' name='password' required maxlength='128' "
                + (signup ? "minlength='8' autocomplete='new-password'" : "autocomplete='current-password'") + "></label><button>"
                + heading + "</button></form><p>" + (signup ? "Already registered? <a href='/login'>Sign in</a>."
                : "New here? <a href='/signup'>Create an account</a>.") + "</p></section>";
    }

    static String editor(Event event, String token) {
        boolean edit = event != null;
        var d = edit ? event.details() : null;
        return """
            <section class="formbox"><h1>%s</h1><form method="post" action="%s">%s
            <label>Event title<input name="title" maxlength="100" required value="%s"></label>
            <label>Venue<input name="venue" maxlength="100" required value="%s"></label>
            <label>Start time (IST)<input type="datetime-local" name="start" required value="%s"></label>
            <label>Total seats<input type="number" name="capacity" min="1" max="10000" required value="%s"></label>
            <button>%s</button> <a href="/mine">Back to my events</a></form></section>
            """.formatted(edit ? "Edit event" : "Host an event", edit ? "/edit" : "/new",
                csrf(token) + (edit ? "<input type='hidden' name='id' value='" + event.id() + "'>" : ""),
                edit ? escape(d.title()) : "", edit ? escape(d.venue()) : "", edit ? d.start() : "",
                edit ? d.capacity() : "", edit ? "Save changes" : "Publish event");
    }

    static String confirmDelete(Event e, String token) {
        return "<section class='formbox'><h1>Delete event?</h1><p>Remove <b>" + escape(e.details().title())
                + "</b> from the programme.</p>" + action("/remove", "Delete event", token, e.id()) + " <a href='/mine'>Keep event</a></section>";
    }

    static String message(String text) {
        return "<section class='formbox'><h1>Request details</h1><p role='alert'>" + escape(text)
                + "</p><a class='button' href='/'>Back to events</a></section>";
    }
}
