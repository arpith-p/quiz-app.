import java.security.SecureRandom;
import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

/**
 * Signed-in sessions and protection against password guessing.
 * A session is a random token held in a cookie; the user and role it stands for
 * are kept here on the server, so the browser cannot claim a different role.
 */
public class SessionManager {

    public static final String COOKIE_NAME = "QUIZSESSION";

    private static final long IDLE_LIMIT_MILLIS = TimeUnit.MINUTES.toMillis(90);
    private static final int MAX_FAILURES = 5;
    private static final long LOCK_MILLIS = TimeUnit.SECONDS.toMillis(30);
    private static final int MAX_TRACKED_IDS = 10_000;

    /** One signed-in browser. */
    public static final class Session {
        private final String token;
        private final String userId;
        private final Role role;
        private final String csrfToken;
        private volatile boolean demoPassword;
        private volatile long lastUsed;

        private Session(String token, String userId, Role role, String csrfToken, boolean demoPassword) {
            this.token = token;
            this.userId = userId;
            this.role = role;
            this.csrfToken = csrfToken;
            this.demoPassword = demoPassword;
            this.lastUsed = now();
        }

        public String getToken() {
            return token;
        }

        public String getUserId() {
            return userId;
        }

        public Role getRole() {
            return role;
        }

        /** Secret that every form carries, so another web site cannot submit forms for the user. */
        public String getCsrfToken() {
            return csrfToken;
        }

        public boolean isDemoPassword() {
            return demoPassword;
        }

        public void clearDemoPassword() {
            demoPassword = false;
        }
    }

    private static final class Failures {
        int count;
        long lockedUntil;
    }

    private final SecureRandom random = new SecureRandom();
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final Map<String, Failures> failures = new ConcurrentHashMap<>();

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }

    private String newToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** Always creates a fresh token, so a token that existed before sign-in is never reused. */
    public Session create(User user, boolean demoPassword) {
        Session session = new Session(newToken(), user.id(), user.role(), newToken(), demoPassword);
        sessions.put(session.token, session);
        return session;
    }

    /** The live session for this token, or null if it is unknown or has been idle too long. */
    public Session find(String token) {
        if (token == null) {
            return null;
        }
        Session session = sessions.get(token);
        if (session == null) {
            return null;
        }
        long now = now();
        if (now - session.lastUsed > IDLE_LIMIT_MILLIS) {
            sessions.remove(token);
            return null;
        }
        session.lastUsed = now;
        return session;
    }

    public void remove(String token) {
        if (token != null) {
            sessions.remove(token);
        }
    }

    /** Signs a user out everywhere except in the browser that is keeping the given token. */
    public void removeOthers(String userId, String keepToken) {
        sessions.values().removeIf(s -> s.userId.equalsIgnoreCase(userId) && !s.token.equals(keepToken));
    }

    // ---------- limit on wrong passwords ----------

    private static String key(String id) {
        return id == null ? "" : id.trim().toLowerCase(Locale.ROOT);
    }

    /** Seconds the person must still wait before another sign-in attempt, or 0. */
    public long lockSecondsLeft(String id) {
        Failures f = failures.get(key(id));
        if (f == null) {
            return 0;
        }
        synchronized (f) {
            long left = f.lockedUntil - now();
            return left > 0 ? (left + 999) / 1000 : 0;
        }
    }

    public void recordFailure(String id) {
        if (failures.size() > MAX_TRACKED_IDS) {
            failures.clear();
        }
        Failures f = failures.computeIfAbsent(key(id), k -> new Failures());
        synchronized (f) {
            if (f.lockedUntil > now()) {
                return;
            }
            f.count++;
            if (f.count >= MAX_FAILURES) {
                f.count = 0;
                f.lockedUntil = now() + LOCK_MILLIS;
            }
        }
    }

    public void clearFailures(String id) {
        failures.remove(key(id));
    }
}
