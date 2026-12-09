import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Accounts kept in a text file: role|id|name|password hash.
 * Passwords are never stored in plain text. Student accounts can be created from the
 * login page; teacher accounts cannot, they are created only by the server (see README).
 */
public class UserStore {

    public static final String DEMO_TEACHER_ID = "teacher";
    public static final String DEMO_TEACHER_PASSWORD = "teacher123";
    public static final String DEMO_STUDENT_PASSWORD = "student123";
    public static final int MIN_PASSWORD_LENGTH = 8;
    public static final int MAX_PASSWORD_LENGTH = 100;

    private static final Pattern VALID_ID = Pattern.compile("[A-Za-z0-9._-]{3,20}");
    private static final int MAX_NAME_LENGTH = 40;
    /** Used to spend the same time on an unknown ID as on a known one. */
    private static final String DUMMY_RECORD = PasswordHasher.hash("not a real password");

    private final Path file;
    private final Map<String, User> users = new LinkedHashMap<>();

    private UserStore(Path file) {
        this.file = file;
    }

    /** Opens the account file. On the very first run it creates the documented demo accounts. */
    public static UserStore open(Path file) throws IOException {
        UserStore store = new UserStore(file);
        if (Files.exists(file)) {
            store.read();
        }
        if (store.users.isEmpty()) {
            store.put(new User(DEMO_TEACHER_ID, "Demo Teacher", Role.TEACHER,
                    PasswordHasher.hash(DEMO_TEACHER_PASSWORD)));
            store.put(new User("student1", "Student One", Role.STUDENT,
                    PasswordHasher.hash(DEMO_STUDENT_PASSWORD)));
            store.put(new User("student2", "Student Two", Role.STUDENT,
                    PasswordHasher.hash(DEMO_STUDENT_PASSWORD)));
            store.save();
        }
        return store;
    }

    private void read() throws IOException {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            List<String> parts = RecordFormat.split(line);
            try {
                if (parts.size() != 4) {
                    throw new IllegalArgumentException("A user line needs 4 fields");
                }
                put(new User(parts.get(1), parts.get(2), Role.valueOf(parts.get(0)), parts.get(3)));
            } catch (IllegalArgumentException e) {
                throw new IOException(file.getFileName() + ", line " + (i + 1) + ": " + e.getMessage(), e);
            }
        }
    }

    private void put(User user) {
        users.put(key(user.id()), user);
    }

    private void save() throws IOException {
        StringBuilder text = new StringBuilder("# role|id|name|password hash. Do not edit by hand.\n");
        for (User user : users.values()) {
            text.append(RecordFormat.join(List.of(user.role().name(), user.id(),
                    user.displayName(), user.passwordRecord()))).append('\n');
        }
        Storage.replace(file, text.toString());
    }

    private static String key(String id) {
        return id.toLowerCase(Locale.ROOT);
    }

    public synchronized User find(String id) {
        return id == null ? null : users.get(key(id.trim()));
    }

    /**
     * Returns the account only if the ID, password and chosen role all match.
     * Choosing the wrong role is treated exactly like a wrong password.
     */
    public User authenticate(String id, String password, Role role) {
        User user = find(id);
        boolean passwordMatches = PasswordHasher.verify(password == null ? "" : password,
                user == null ? DUMMY_RECORD : user.passwordRecord());
        return user != null && passwordMatches && user.role() == role ? user : null;
    }

    /** Creates a student account. This is the only account type that can be created from the web. */
    public synchronized User registerStudent(String id, String name, String password)
            throws InvalidInputException, IOException {
        id = id == null ? "" : id.trim();
        name = name == null ? "" : name.trim().replaceAll("\\s+", " ");
        if (!VALID_ID.matcher(id).matches()) {
            throw new InvalidInputException(
                    "Student ID must be 3 to 20 characters: letters, digits, dot, dash or underscore");
        }
        if (name.isEmpty() || name.length() > MAX_NAME_LENGTH || hasControlCharacters(name)) {
            throw new InvalidInputException("Enter your name (up to " + MAX_NAME_LENGTH + " characters)");
        }
        validatePassword(password);
        if (users.containsKey(key(id))) {
            throw new InvalidInputException("This ID is already taken");
        }
        User user = new User(id, name, Role.STUDENT, PasswordHasher.hash(password));
        put(user);
        save();
        return user;
    }

    /** Server-side only (start-up option). Creates a teacher or changes that teacher's password. */
    public synchronized User addOrUpdateTeacher(String id, String password)
            throws InvalidInputException, IOException {
        if (id == null || !VALID_ID.matcher(id).matches()) {
            throw new InvalidInputException("Teacher ID must be 3 to 20 letters, digits, dot, dash or underscore");
        }
        validatePassword(password);
        User existing = users.get(key(id));
        if (existing != null && existing.role() != Role.TEACHER) {
            throw new InvalidInputException("That ID belongs to a student account");
        }
        User user = new User(existing == null ? id : existing.id(),
                existing == null ? "Teacher " + id : existing.displayName(),
                Role.TEACHER, PasswordHasher.hash(password));
        put(user);
        save();
        return user;
    }

    public synchronized void changePassword(String id, String newPassword)
            throws InvalidInputException, IOException {
        validatePassword(newPassword);
        User user = users.get(key(id));
        if (user == null) {
            throw new InvalidInputException("Account not found");
        }
        put(new User(user.id(), user.displayName(), user.role(), PasswordHasher.hash(newPassword)));
        save();
    }

    public static void validatePassword(String password) throws InvalidInputException {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH
                || password.length() > MAX_PASSWORD_LENGTH) {
            throw new InvalidInputException("The password must have " + MIN_PASSWORD_LENGTH
                    + " to " + MAX_PASSWORD_LENGTH + " characters");
        }
        if (password.equals(DEMO_TEACHER_PASSWORD) || password.equals(DEMO_STUDENT_PASSWORD)) {
            throw new InvalidInputException("That password is published in the README. Choose another one");
        }
    }

    private static boolean hasControlCharacters(String text) {
        return text.chars().anyMatch(Character::isISOControl);
    }

    public synchronized List<User> students() {
        List<User> students = new ArrayList<>();
        for (User user : users.values()) {
            if (user.role() == Role.STUDENT) {
                students.add(user);
            }
        }
        return students;
    }
}
