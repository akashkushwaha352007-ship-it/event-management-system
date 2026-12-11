package campus.events;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.Objects;

final class Database {
    private final String url;

    Database(String url) {
        this.url = url;
    }

    Connection open() throws SQLException {
        return DriverManager.getConnection(url, "sa", "");
    }

    @FunctionalInterface
    interface Work<T> {
        T run(Connection connection) throws SQLException;
    }

    <T> T transaction(Work<T> operation) throws SQLException {
        try (Connection connection = open()) {
            connection.setAutoCommit(false);
            try {
                T result = operation.run(connection);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException failure) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackFailure) {
                    failure.addSuppressed(rollbackFailure);
                }
                throw failure;
            }
        }
    }

    void initialize() throws SQLException, IOException {
        try (var input = Objects.requireNonNull(getClass().getResourceAsStream("/schema.sql"));
             var connection = open(); var statement = connection.createStatement()) {
            for (String sql : new String(input.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
                if (!sql.isBlank()) statement.execute(sql);
            }
        }
        // The reserved, passwordless catalogue owner marks a completed first-run seed.
        transaction(connection -> {
            try (var statement = connection.createStatement();
                 var existing = statement.executeQuery("SELECT id FROM accounts WHERE email='catalogue@campus.invalid'")) {
                if (existing.next()) return null;
            }
            long host;
            try (var insert = connection.prepareStatement(
                    "INSERT INTO accounts(name,email) VALUES ('Campus Activities','catalogue@campus.invalid')",
                    Statement.RETURN_GENERATED_KEYS)) {
                insert.executeUpdate();
                try (var keys = insert.getGeneratedKeys()) { keys.next(); host = keys.getLong(1); }
            }
            var day = Event.now().toLocalDate();
            EventStore.insert(connection, host, new Event.Details("Print & Paper Studio", "Design Lab", day.plusDays(2).atTime(14, 0), 24));
            EventStore.insert(connection, host, new Event.Details("Campus Jazz Session", "Open Air Theatre", day.plusDays(5).atTime(17, 30), 80));
            EventStore.insert(connection, host, new Event.Details("Build Night", "Innovation Lab", day.plusDays(8).atTime(18, 0), 36));
            return null;
        });
    }
}
