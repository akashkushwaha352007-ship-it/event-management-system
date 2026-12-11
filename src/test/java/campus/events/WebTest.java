package campus.events;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.*;

class WebTest {
    @TempDir Path temp;
    private URI base;
    private final HttpClient browser = HttpClient.newBuilder()
            .cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();

    private HttpResponse<String> get(String path) throws Exception {
        return browser.send(HttpRequest.newBuilder(base.resolve(path)).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, Map<String,String> fields) throws Exception {
        String body = fields.entrySet().stream().map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
        return browser.send(HttpRequest.newBuilder(base.resolve(path)).header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static String token(String html) {
        var match = Pattern.compile("name='csrf' value='([^']+)'").matcher(html);
        assertTrue(match.find(), "Page contains a usable form token");
        return match.group(1);
    }

    @Test void servletSessionSupportsSignupHostingBookingCancellationAndLogout() throws Exception {
        var db = new Database("jdbc:h2:file:" + temp.resolve("events"));
        var server = Application.start(0, temp, db);
        try {
            base = URI.create("http://127.0.0.1:" + server.getConnector().getLocalPort());
            assertEquals(303, get("/mine").statusCode());
            var signup = get("/signup");
            var form = Map.of("csrf", token(signup.body()), "name", "Review Guest", "email", "guest@example.test", "password", "demo-password");
            assertEquals(303, post("/signup", form).statusCode());
            String csrf = token(get("/").body());
            assertNotEquals(csrf, form.get("csrf"));
            assertEquals(403, post("/new", Map.of()).statusCode());
            assertEquals(303, post("/new", Map.of("csrf", csrf, "title", "Design critique", "venue", "Studio A",
                    "start", Event.now().plusDays(1).withNano(0).toString(), "capacity", "6")).statusCode());
            assertTrue(get("/mine").body().contains("Design critique"));
            long sample = new EventStore(db).list(0, false).stream().filter(e -> e.details().title().equals("Build Night"))
                    .findFirst().orElseThrow().id();
            Map<String,String> booking = Map.of("csrf", csrf, "id", Long.toString(sample));
            assertEquals(303, post("/reserve", booking).statusCode());
            assertTrue(get("/mine").body().contains("Seat confirmed"));
            assertEquals(303, post("/cancel", booking).statusCode());
            assertFalse(get("/mine").body().contains("Build Night"));
            assertEquals(303, post("/logout", Map.of("csrf", csrf)).statusCode());
            assertEquals("/login", get("/mine").headers().firstValue("Location").orElseThrow());
            String signin = token(get("/login").body());
            assertEquals(401, post("/login", Map.of("csrf", signin, "email", "guest@example.test", "password", "incorrect")).statusCode());
            assertEquals(303, post("/login", Map.of("csrf", signin, "email", "GUEST@example.test", "password", "demo-password")).statusCode());
            assertTrue(get("/mine").body().contains("Design critique"));
        } finally { server.stop(); server.destroy(); }
    }
}
