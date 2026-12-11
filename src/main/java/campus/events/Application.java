package campus.events;

import jakarta.servlet.SessionTrackingMode;
import org.apache.catalina.startup.Tomcat;
import org.apache.catalina.session.StandardManager;
import java.nio.file.*;
import java.util.Set;

public final class Application {
    private Application() {}

    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(System.getProperty("ems.port", "8080"));
        Path data = Files.createDirectories(Path.of(System.getProperty("ems.data", "data"))).toAbsolutePath();
        Path runtime = Files.createDirectories(Path.of(System.getProperty("ems.runtime", "runtime"))).toAbsolutePath();
        var server = start(port, runtime, new Database("jdbc:h2:file:" + data.resolve("events") + ";DB_CLOSE_ON_EXIT=FALSE"));
        System.out.println("Event Management System is ready at http://127.0.0.1:" + server.getConnector().getLocalPort());
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try { server.stop(); server.destroy(); }
            catch (Exception e) { System.err.println("Shutdown failed: " + e.getMessage()); }
        }));
        server.getServer().await();
    }

    static Tomcat start(int port, Path runtime, Database db) throws Exception {
        db.initialize();
        var server = new Tomcat();
        server.setBaseDir(runtime.toString());
        server.setPort(port);
        server.getConnector().setProperty("address", "127.0.0.1");
        var context = server.addContext("", runtime.toString());
        var manager = new StandardManager();
        manager.setPathname(null);
        context.setManager(manager);
        context.setUseHttpOnly(true);
        context.setSessionTimeout(30);
        context.addServletContainerInitializer((classes, servletContext) ->
                servletContext.setSessionTrackingModes(Set.of(SessionTrackingMode.COOKIE)), Set.of());
        var web = new Web(db);
        Tomcat.addServlet(context, "events", web).setLoadOnStartup(1);
        context.addServletMappingDecoded("/", "events");
        server.start();
        return server;
    }
}
