package campus.events;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.*;
import java.sql.*;
import java.util.*;
import java.util.regex.Pattern;

final class Accounts {
    record Member(long id, String name) implements java.io.Serializable {}
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final SecureRandom RANDOM = new SecureRandom();
    private final Database db;

    Accounts(Database db) { this.db = db; }

    Member signUp(String name, String email, String password) throws SQLException {
        name = Problem.required(name, "Name", 60);
        email = Problem.required(email, "Email", 200).toLowerCase(Locale.ROOT);
        if (!EMAIL.matcher(email).matches()) throw new Problem(400, "Enter a valid email address.");
        if (password == null || password.length() < 8 || password.length() > 128) {
            throw new Problem(400, "Use a password of 8 to 128 characters.");
        }
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        var encoder = Base64.getEncoder();
        String hash = encoder.encodeToString(salt) + "." + encoder.encodeToString(derive(password, salt));
        try (var c = db.open(); var p = c.prepareStatement(
                "INSERT INTO accounts(name,email,password_hash) VALUES(?,?,?)", Statement.RETURN_GENERATED_KEYS)) {
            p.setString(1, name);
            p.setString(2, email);
            p.setString(3, hash);
            p.executeUpdate();
            try (var keys = p.getGeneratedKeys()) { keys.next(); return new Member(keys.getLong(1), name); }
        } catch (SQLException e) {
            if ("23505".equals(e.getSQLState())) throw new Problem(409, "This email already has an account.");
            throw e;
        }
    }

    Member signIn(String email, String password) throws SQLException {
        var invalid = new Problem(401, "The email or password is incorrect.");
        if (email == null || password == null || password.length() > 128) throw invalid;
        try (var c = db.open(); var p = c.prepareStatement("SELECT * FROM accounts WHERE email=?")) {
            p.setString(1, email.strip().toLowerCase(Locale.ROOT));
            try (var row = p.executeQuery()) {
                if (!row.next() || row.getString("password_hash") == null) throw invalid;
                var parts = row.getString("password_hash").split("\\.");
                var decoder = Base64.getDecoder();
                if (!MessageDigest.isEqual(decoder.decode(parts[1]), derive(password, decoder.decode(parts[0])))) throw invalid;
                return new Member(row.getLong("id"), row.getString("name"));
            }
        }
    }

    private static byte[] derive(String password, byte[] salt) {
        var key = new PBEKeySpec(password.toCharArray(), salt, 210000, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(key).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Password hashing is unavailable", e);
        } finally {
            key.clearPassword();
        }
    }
}
