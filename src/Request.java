import java.util.Map;

/** What the browser sent, already split into its parts, plus the signed-in session if there is one. */
public final class Request {

    private final String method;
    private final String path;
    private final Map<String, String> query;
    private final Map<String, String> form;
    private final SessionManager.Session session;

    public Request(String method, String path, Map<String, String> query, Map<String, String> form,
                   SessionManager.Session session) {
        this.method = method;
        this.path = path;
        this.query = query;
        this.form = form;
        this.session = session;
    }

    public String getMethod() {
        return method;
    }

    public String getPath() {
        return path;
    }

    /** A value from the address (?name=value). Never null. */
    public String query(String name) {
        return query.getOrDefault(name, "");
    }

    /** A value from the submitted form. Never null. */
    public String form(String name) {
        return form.getOrDefault(name, "");
    }

    /** The submitted form without the secret token and passwords, to fill a form in again after an error. */
    public Map<String, String> formCopy() {
        Map<String, String> copy = new java.util.HashMap<>(form);
        copy.remove("csrf");
        copy.keySet().removeIf(key -> key.toLowerCase().contains("password"));
        return copy;
    }

    /** The signed-in session, or null when nobody is signed in. */
    public SessionManager.Session getSession() {
        return session;
    }

    /** ID of the signed-in user. Only call this from a page that requires sign-in. */
    public String userId() {
        return session.getUserId();
    }

    /** Whole number from the address, or the fallback when it is missing or not a number. */
    public int queryInt(String name, int fallback) {
        try {
            return Integer.parseInt(query(name).trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public int formInt(String name) throws InvalidInputException {
        String value = form.get(name);
        if (value == null) {
            throw new InvalidInputException("Missing value: " + name);
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new InvalidInputException("Value of " + name + " must be a whole number");
        }
    }
}
