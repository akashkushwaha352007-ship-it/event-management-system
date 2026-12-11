package campus.events;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.UUID;

final class Web extends HttpServlet {
    private final Database db;
    private final Accounts accounts;
    private final EventStore events;
    private BoardSummary summary;

    Web(Database db) {
        this.db = db;
        this.accounts = new Accounts(db);
        this.events = new EventStore(db);
    }

    @Override public void init() throws ServletException {
        try { summary = new BoardSummary(db); }
        catch (SQLException e) { throw new ServletException("Cannot initialize board summary", e); }
    }

    @Override public void destroy() { if (summary != null) summary.close(); }

    @Override protected void service(HttpServletRequest req, HttpServletResponse res) throws IOException, ServletException {
        req.setCharacterEncoding(StandardCharsets.UTF_8.name());
        res.setHeader("X-Content-Type-Options", "nosniff");
        res.setHeader("Cache-Control", "no-store");
        res.setHeader("Content-Security-Policy", "default-src 'none'; style-src 'self'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'");
        try {
            super.service(req, res);
        } catch (Problem e) {
            res.setStatus(e.status);
            render(req, res, "Request details", Pages.message(e.getMessage()));
        } catch (PersistenceFailure e) {
            getServletContext().log("Database request failed", e.getCause());
            res.setStatus(500);
            render(req, res, "Database unavailable", Pages.message("The database could not complete this request. Please try again."));
        }
    }

    private static final class PersistenceFailure extends RuntimeException {
        PersistenceFailure(SQLException cause) { super(cause); }
    }

    @Override protected void doGet(HttpServletRequest req, HttpServletResponse res) throws IOException {
        String path = req.getRequestURI();
        if (path.equals("/style.css")) {
            res.setContentType("text/css;charset=UTF-8");
            try (var css = Web.class.getResourceAsStream("/style.css")) { css.transferTo(res.getOutputStream()); }
            return;
        }
        var member = member(req);
        long actor = member == null ? 0 : member.id();
        try {
            switch (path) {
                case "/", "/mine" -> {
                    boolean mine = path.equals("/mine");
                    if (mine && member == null) { redirect(res, "/login"); return; }
                    render(req, res, mine ? "My events" : "Campus events",
                            Pages.board(events.list(actor, mine), actor, token(req), summary.latest(), mine));
                }
                case "/login", "/signup" -> render(req, res, path.equals("/login") ? "Sign in" : "Create account",
                        Pages.auth(path.equals("/signup"), token(req)));
                case "/new", "/edit", "/remove" -> {
                    if (member == null) { redirect(res, "/login"); return; }
                    Event event = path.equals("/new") ? null : events.get(id(req), actor);
                    if (event != null) event.requireOwner(actor);
                    if (path.equals("/remove")) {
                        render(req, res, "Delete event", Pages.confirmDelete(event, token(req)));
                    } else {
                        if (event != null) event.requireUpcoming();
                        render(req, res, event == null ? "Host an event" : "Edit event", Pages.editor(event, token(req)));
                    }
                }
                default -> throw new Problem(404, "This page could not be found.");
            }
        } catch (SQLException e) { throw new PersistenceFailure(e); }
    }

    @Override protected void doPost(HttpServletRequest req, HttpServletResponse res) throws IOException {
        var session = req.getSession(false);
        if (session == null || !(session.getAttribute("csrf") instanceof String expected)
                || !expected.equals(req.getParameter("csrf"))) {
            throw new Problem(403, "Your form has expired. Open the page again and retry.");
        }
        String path = req.getRequestURI();
        try {
            if (path.equals("/login") || path.equals("/signup")) {
                String email = req.getParameter("email");
                String password = req.getParameter("password");
                var user = path.equals("/login") ? accounts.signIn(email, password)
                        : accounts.signUp(req.getParameter("name"), email, password);
                req.changeSessionId();
                session.setAttribute("member", user);
                session.setAttribute("csrf", UUID.randomUUID().toString());
                redirect(res, "/");
                return;
            }
            var user = member(req);
            if (user == null) throw new Problem(401, "Please sign in to continue.");
            if (path.equals("/logout")) {
                session.invalidate();
                redirect(res, "/");
                return;
            }
            long actor = user.id();
            String notice = switch (path) {
                case "/new" -> { events.create(actor, details(req)); yield "Event published."; }
                case "/edit" -> { events.edit(id(req), actor, details(req)); yield "Changes saved."; }
                case "/remove" -> { events.delete(id(req), actor); yield "Event deleted."; }
                case "/reserve" -> { events.reserve(id(req), actor); yield "Your seat is confirmed."; }
                case "/cancel" -> { events.cancel(id(req), actor); yield "Booking cancelled. The seat is available again."; }
                default -> throw new Problem(404, "This action could not be found.");
            };
            session.setAttribute("notice", notice);
            redirect(res, "/mine");
        } catch (SQLException e) { throw new PersistenceFailure(e); }
    }

    private static long id(HttpServletRequest req) {
        try { return Long.parseLong(req.getParameter("id")); }
        catch (NumberFormatException e) { throw new Problem(400, "Choose a valid event."); }
    }

    private static Event.Details details(HttpServletRequest req) {
        try {
            String start = Problem.required(req.getParameter("start"), "Start time", 35);
            return new Event.Details(req.getParameter("title"), req.getParameter("venue"),
                    LocalDateTime.parse(start), Integer.parseInt(req.getParameter("capacity")));
        } catch (DateTimeParseException | NumberFormatException e) {
            throw new Problem(400, "Enter a valid start time and whole-number capacity.");
        }
    }

    private static Accounts.Member member(HttpServletRequest req) {
        var session = req.getSession(false);
        return session == null ? null : (Accounts.Member) session.getAttribute("member");
    }

    private static String token(HttpServletRequest req) {
        var session = req.getSession();
        synchronized (session) {
            var token = (String) session.getAttribute("csrf");
            if (token == null) { token = UUID.randomUUID().toString(); session.setAttribute("csrf", token); }
            return token;
        }
    }

    private static void redirect(HttpServletResponse res, String path) {
        res.setStatus(HttpServletResponse.SC_SEE_OTHER);
        res.setHeader("Location", path);
    }

    private static void render(HttpServletRequest req, HttpServletResponse res, String title, String body) throws IOException {
        var session = req.getSession();
        String notice = (String) session.getAttribute("notice");
        session.removeAttribute("notice");
        res.setContentType("text/html;charset=UTF-8");
        res.getWriter().write(Pages.layout(title, member(req), token(req), notice, body));
    }
}
