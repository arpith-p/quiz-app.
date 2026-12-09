import java.io.IOException;
import java.net.BindException;
import java.nio.file.Path;
import java.util.Properties;

/** Entry point: reads the optional settings, loads questions, accounts and results, and starts the server. */
public class QuizApplication {

    public static void main(String[] args) {
        try {
            Properties settings = readArguments(args);
            int port = readNumber(settings, "port", 8080);
            int secondsPerQuestion = readNumber(settings, "secondsPerQuestion", 30);
            int passPercentage = readNumber(settings, "passPercentage", 40);
            Path dataDir = Path.of(settings.getProperty("dataDir", "data"));
            boolean allowRegistration = !"false".equalsIgnoreCase(settings.getProperty("allowRegistration", "true"));

            QuestionBank bank = QuestionBank.load(Path.of("questions.txt"));
            bank.useTeacherFile(dataDir.resolve("teacher-questions.txt"));
            UserStore users = UserStore.open(dataDir.resolve("users.txt"));
            addTeacherIfRequested(settings, users);
            AttemptStore attempts = AttemptStore.open(dataDir.resolve("attempts.txt"));
            QuizManager manager = new QuizManager(bank, attempts, secondsPerQuestion, passPercentage);
            WebServer server = new WebServer(port, manager, users, attempts, Path.of("web"), allowRegistration);
            server.start();

            System.out.println("Loaded " + bank.size() + " questions (" + bank.teacherCreatedCount()
                    + " added by teachers) and " + attempts.size() + " saved results.");
            System.out.println("Data folder: " + dataDir.toAbsolutePath());
            System.out.println("Quiz App is running at http://localhost:" + server.getPort());
            printDemoWarning(users);
            System.out.println("Press Ctrl+C to stop.");
        } catch (BindException e) {
            System.err.println("The port is already in use. Try: --port=8081");
            System.exit(1);
        } catch (IOException | IllegalArgumentException | InvalidInputException e) {
            System.err.println("Could not start the application: " + e.getMessage());
            System.exit(1);
        }
    }

    /** --addTeacher=ID:password creates a teacher account, or sets that teacher's password. */
    private static void addTeacherIfRequested(Properties settings, UserStore users)
            throws IOException, InvalidInputException {
        String value = settings.getProperty("addTeacher");
        if (value == null) {
            return;
        }
        int colon = value.indexOf(':');
        if (colon < 1) {
            throw new IllegalArgumentException("Use --addTeacher=ID:password");
        }
        User teacher = users.addOrUpdateTeacher(value.substring(0, colon), value.substring(colon + 1));
        System.out.println("Teacher account ready: " + teacher.id());
    }

    private static void printDemoWarning(UserStore users) {
        User teacher = users.find(UserStore.DEMO_TEACHER_ID);
        if (teacher != null && teacher.role() == Role.TEACHER
                && PasswordHasher.verify(UserStore.DEMO_TEACHER_PASSWORD, teacher.passwordRecord())) {
            System.out.println();
            System.out.println("WARNING: the teacher account still uses the demo password from the README.");
            System.out.println("Anyone who has read the README can sign in as the teacher. Sign in and open");
            System.out.println("Account to change it. This is a classroom demo, not a secure login system.");
            System.out.println();
        }
    }

    /** Optional settings are given as --name=value, for example --port=8081. */
    static Properties readArguments(String[] args) {
        Properties settings = new Properties();
        for (String arg : args) {
            int equals = arg.indexOf('=');
            if (!arg.startsWith("--") || equals < 3) {
                throw new IllegalArgumentException("Unknown argument: " + arg);
            }
            settings.setProperty(arg.substring(2, equals), arg.substring(equals + 1));
        }
        return settings;
    }

    private static int readNumber(Properties settings, String name, int fallback) {
        String value = settings.getProperty(name);
        if (value == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Setting " + name + " must be a whole number");
        }
    }
}
