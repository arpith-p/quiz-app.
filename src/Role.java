/** The two kinds of account. The role of a signed-in user always comes from the server, never from a request. */
public enum Role {
    STUDENT("Student", "/student"),
    TEACHER("Teacher", "/teacher");

    private final String label;
    private final String homePath;

    Role(String label, String homePath) {
        this.label = label;
        this.homePath = homePath;
    }

    public String getLabel() {
        return label;
    }

    /** First page the user sees after signing in. */
    public String getHomePath() {
        return homePath;
    }

    /** Value used in forms, or null if the text is not a known role. */
    public static Role fromParameter(String text) {
        if ("student".equalsIgnoreCase(text)) {
            return STUDENT;
        }
        if ("teacher".equalsIgnoreCase(text)) {
            return TEACHER;
        }
        return null;
    }
}
