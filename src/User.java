/** One account. The ID is what ties quiz attempts and results to a student. */
public record User(String id, String displayName, Role role, String passwordRecord) {
}
