package campus.events;

/** An expected validation, authorization or booking failure that is safe to display. */
final class Problem extends RuntimeException {
    final int status;

    Problem(int status, String message) {
        super(message);
        this.status = status;
    }

    static String required(String value, String label, int limit) {
        String cleaned = value == null ? "" : value.strip();
        if (cleaned.isEmpty() || cleaned.length() > limit) {
            throw new Problem(400, label + " must contain 1 to " + limit + " characters.");
        }
        return cleaned;
    }
}
