
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;

/** Dependency free tests for the Java logic. Run with test.sh or test.bat. */
public class TestRunner {

    private interface Body {
        void run() throws Exception;
    }

    private static int passed;
    private static int failed;

    public static void main(String[] args) throws Exception {
        QuestionBank bank = QuestionBank.load(Path.of("questions.txt"));

        test("Question bank loads all 36 questions", () -> equal(36, bank.size()));
        test("Bank has four categories with 9 questions each", () -> {
            equal(4, bank.getCategories().size());
            for (String c : bank.getCategories()) {
                equal(9, bank.filter(c, "All").size());
            }
        });
        test("Each category has 3 questions per difficulty", () -> {
            for (String c : bank.getCategories()) {
                for (Difficulty d : Difficulty.values()) {
                    equal(3, bank.filter(c, d.getLabel()).size());
                }
            }
        });
        test("Shuffling options keeps the same correct answer", () -> {
            Random random = new Random(7);
            for (Question q : bank.filter("All", "All")) {
                for (int i = 0; i < 20; i++) {
                    Question copy = q.prepareForAttempt(random);
                    equal(q.getOptions().get(q.getCorrectIndex()),
                            copy.getOptions().get(copy.getCorrectIndex()));
                }
            }
        });
        test("True or false options keep a fixed order", () -> {
            Question q = new TrueFalseQuestion("C", Difficulty.EASY, "T", false, "");
            equal(List.of("True", "False"), q.prepareForAttempt(new Random()).getOptions());
            equal(1, q.getCorrectIndex());
        });
        test("Question constructor rejects invalid data", () -> {
            throwsType(IllegalArgumentException.class, () -> new MultipleChoiceQuestion(
                    "C", Difficulty.EASY, "T", List.of("a", "b"), 0, ""));
            throwsType(IllegalArgumentException.class, () -> new MultipleChoiceQuestion(
                    "C", Difficulty.EASY, "T", List.of("a", "b", "c", "d"), 4, ""));
        });
        test("Malformed question file is reported with its line number", () -> {
            Path file = Files.createTempFile("bad", ".txt");
            try {
                Files.writeString(file, "# comment\nMCQ|Java|Easy|Text|a|b|c|d|Z|why\n");
                try {
                    QuestionBank.load(file);
                    throw new AssertionError("no exception");
                } catch (IOException e) {
                    check(e.getMessage().contains("line 2"), e.getMessage());
                }
            } finally {
                Files.delete(file);
            }
        });

        test("Timer counts down with the clock", () -> {
            AtomicLong now = new AtomicLong(1000);
            TimerManager t = new TimerManager(5000, now::get);
            t.start();
            equal(5000L, t.getRemainingMillis());
            now.addAndGet(1200);
            equal(3800L, t.getRemainingMillis());
            check(!t.isExpired(), "expired too early");
        });
        test("Timer never becomes negative", () -> {
            AtomicLong now = new AtomicLong();
            TimerManager t = new TimerManager(5000, now::get);
            t.start();
            now.set(999_999);
            equal(0L, t.getRemainingMillis());
            check(t.isExpired(), "not expired");
        });
        test("Starting the timer again does not reset it", () -> {
            AtomicLong now = new AtomicLong();
            TimerManager t = new TimerManager(5000, now::get);
            t.start();
            now.set(3000);
            t.start();
            equal(2000L, t.getRemainingMillis());
        });
        test("Stopped timer stays frozen", () -> {
            AtomicLong now = new AtomicLong();
            TimerManager t = new TimerManager(5000, now::get);
            t.start();
            now.set(1000);
            t.stop();
            now.set(60_000);
            equal(4000L, t.getRemainingMillis());
            equal(1000L, t.getElapsedMillis());
        });

        test("All correct answers give 100 percent and a pass", () -> {
            Quiz quiz = quiz(new AtomicLong());
            quiz.answer(0, 0);
            quiz.answer(1, 0);
            quiz.answer(2, 0);
            Result r = quiz.submit();
            equal(3, r.getCorrect());
            equal(6, r.getMarksObtained());
            equal(6, r.getTotalMarks());
            equal(100.0, r.getPercentage());
            check(r.isPassed(), "should pass");
            check(!r.isAutoSubmitted(), "manual submit");
        });
        test("Mixed answers are scored by marks", () -> {
            Quiz quiz = quiz(new AtomicLong());
            quiz.answer(0, 0);   // easy, correct, 1 mark
            quiz.answer(1, 2);   // medium, wrong
            Result r = quiz.submit();
            equal(1, r.getCorrect());
            equal(1, r.getIncorrect());
            equal(1, r.getUnanswered());
            equal(1, r.getMarksObtained());
            equal(16.67, r.getPercentage());
            check(!r.isPassed(), "should fail");
        });
        test("Nothing answered gives zero", () -> {
            Result r = quiz(new AtomicLong()).submit();
            equal(3, r.getUnanswered());
            equal(0.0, r.getPercentage());
        });
        test("Pass mark boundary: exactly 40 percent passes", () -> {
            List<Question> list = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                list.add(mcq(Difficulty.EASY));
            }
            check(Result.evaluate(list, new int[] {0, 0, -1, -1, -1}, 40, false, 0).isPassed(), "40%");
            check(!Result.evaluate(list, new int[] {0, -1, -1, -1, -1}, 40, false, 0).isPassed(), "20%");
        });
        test("Changing and clearing an answer", () -> {
            Quiz quiz = quiz(new AtomicLong());
            quiz.answer(0, 2);
            quiz.answer(0, 0);
            quiz.answer(1, 1);
            quiz.answer(1, Result.NOT_ANSWERED);
            Result r = quiz.submit();
            equal(1, r.getCorrect());
            equal(2, r.getUnanswered());
        });
        test("Invalid question or option number is rejected", () -> {
            Quiz quiz = quiz(new AtomicLong());
            throwsType(InvalidInputException.class, () -> quiz.answer(3, 0));
            throwsType(InvalidInputException.class, () -> quiz.answer(-1, 0));
            throwsType(InvalidInputException.class, () -> quiz.answer(0, 4));
            throwsType(InvalidInputException.class, () -> quiz.answer(0, -2));
        });
        test("Expired quiz is submitted automatically with saved answers", () -> {
            AtomicLong now = new AtomicLong();
            Quiz quiz = quiz(now);
            quiz.answer(0, 0);
            now.set(10_000);
            check(quiz.isSubmitted(), "not submitted");
            check(quiz.getResult().isAutoSubmitted(), "not automatic");
            equal(1, quiz.getResult().getCorrect());
            equal(10_000L, quiz.getResult().getTimeTakenMillis());
        });
        test("No answer is accepted after the time expires", () -> {
            AtomicLong now = new AtomicLong();
            Quiz quiz = quiz(now);
            now.set(10_001);
            throwsType(QuizClosedException.class, () -> quiz.answer(0, 0));
            equal(0, quiz.getResult().getCorrect());
        });
        test("Submitting twice returns the same result", () -> {
            Quiz quiz = quiz(new AtomicLong());
            Result first = quiz.submit();
            check(first == quiz.submit(), "different result");
            throwsType(QuizClosedException.class, () -> quiz.answer(0, 0));
        });

        QuizManager manager = new QuizManager(bank, 1, 40);
        test("Manager creates a quiz without repeated questions", () -> {
            Quiz quiz = manager.startQuiz(student(), "All", "All", 20);
            equal(20, quiz.getQuestions().size());
            equal(20L, quiz.getQuestions().stream().map(Question::getText).distinct().count());
            equal(20_000L, quiz.getDurationMillis());
        });
        test("Question order is randomised", () -> {
            List<String> orders = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                orders.add(manager.startQuiz(student(), "All", "All", 10).getQuestions().stream()
                        .map(Question::getText).toList().toString());
            }
            check(orders.stream().distinct().count() > 1, "always the same order");
        });
        test("Short pool gives a shorter quiz", () ->
                equal(3, manager.startQuiz(student(), "Java Basics", "Hard", 10).getQuestions().size()));
        test("Manager rejects invalid settings", () -> {
            throwsType(InvalidInputException.class, () -> manager.startQuiz(student(), "History", "All", 5));
            throwsType(InvalidInputException.class, () -> manager.startQuiz(student(), "All", "Extreme", 5));
            throwsType(InvalidInputException.class, () -> manager.startQuiz(student(), "All", "All", 0));
            throwsType(InvalidInputException.class, () -> manager.startQuiz(student(), "All", "All", 1000));
            throwsType(QuizNotFoundException.class, () -> manager.getQuiz("nope", "s1"));
            throwsType(QuizNotFoundException.class, () -> manager.getQuiz(null, "s1"));
        });
        test("Scheduler submits a real quiz after its time (5 seconds)", () -> {
            Quiz quiz = manager.startQuiz(student(), "All", "All", 5);
            Thread.sleep(5400);
            equal(0L, quiz.getRemainingMillis());
            check(quiz.getResult().isAutoSubmitted(), "not automatic");
        });
        manager.shutdown();


        // ---------- accounts, roles and permissions in the Java classes ----------

        test("Record format keeps | and \\ inside a field", () -> {
            List<String> fields = List.of("a|b", "c\\d", "plain", "");
            equal(fields, RecordFormat.split(RecordFormat.join(fields)));
            equal(List.of("MCQ", "x"), RecordFormat.split("MCQ|x"));
        });
        test("Password hash is salted, verifies, and rejects a wrong password", () -> {
            String one = PasswordHasher.hash("secret-pass");
            String two = PasswordHasher.hash("secret-pass");
            check(!one.equals(two), "same salt");
            check(!one.contains("secret-pass"), "plain text stored");
            check(PasswordHasher.verify("secret-pass", one), "should verify");
            check(!PasswordHasher.verify("Secret-pass", one), "wrong password accepted");
            check(!PasswordHasher.verify("x", "garbage"), "garbage record accepted");
        });
        test("First start creates demo accounts; passwords are not stored in plain text", () -> {
            Path dir = Files.createTempDirectory("users");
            UserStore users = UserStore.open(dir.resolve("users.txt"));
            check(users.authenticate("teacher", "teacher123", Role.TEACHER) != null, "teacher login");
            check(users.authenticate("student1", "student123", Role.STUDENT) != null, "student login");
            String file = Files.readString(dir.resolve("users.txt"));
            check(!file.contains("teacher123") && !file.contains("student123"), "plain text in file");
        });
        test("A student account cannot sign in as teacher, and a wrong password fails", () -> {
            UserStore users = UserStore.open(Files.createTempDirectory("users").resolve("users.txt"));
            check(users.authenticate("student1", "student123", Role.TEACHER) == null, "student as teacher");
            check(users.authenticate("teacher", "teacher123", Role.STUDENT) == null, "teacher as student");
            check(users.authenticate("teacher", "wrong", Role.TEACHER) == null, "wrong password");
            check(users.authenticate("nobody", "teacher123", Role.TEACHER) == null, "unknown id");
        });
        test("Registration only makes students, rejects duplicates and weak input", () -> {
            UserStore users = UserStore.open(Files.createTempDirectory("users").resolve("users.txt"));
            User u = users.registerStudent("1MJ25AI005", "Arpith", "a-good-password");
            equal(Role.STUDENT, u.role());
            check(users.authenticate("1mj25ai005", "a-good-password", Role.STUDENT) != null, "ID is not case sensitive");
            throwsType(InvalidInputException.class, () -> users.registerStudent("1mj25ai005", "Other", "another-pass1"));
            throwsType(InvalidInputException.class, () -> users.registerStudent("teacher", "Fake", "another-pass1"));
            throwsType(InvalidInputException.class, () -> users.registerStudent("ab", "Short id", "another-pass1"));
            throwsType(InvalidInputException.class, () -> users.registerStudent("new.student", "Name", "short"));
            throwsType(InvalidInputException.class, () -> users.registerStudent("new.student", "Name", "student123"));
            throwsType(InvalidInputException.class, () -> users.registerStudent("a b c", "Name", "another-pass1"));
        });
        test("Accounts survive a restart; password change replaces the old password", () -> {
            Path file = Files.createTempDirectory("users").resolve("users.txt");
            UserStore first = UserStore.open(file);
            first.registerStudent("kept.student", "Kept", "first-password");
            first.changePassword("kept.student", "second-password");
            UserStore second = UserStore.open(file);
            check(second.authenticate("kept.student", "second-password", Role.STUDENT) != null, "new password");
            check(second.authenticate("kept.student", "first-password", Role.STUDENT) == null, "old password");
        });
        test("Teacher accounts can only be added by the server, and not over a student ID", () -> {
            UserStore users = UserStore.open(Files.createTempDirectory("users").resolve("users.txt"));
            users.addOrUpdateTeacher("mrs.rao", "classroom-pass");
            check(users.authenticate("mrs.rao", "classroom-pass", Role.TEACHER) != null, "new teacher");
            throwsType(InvalidInputException.class, () -> users.addOrUpdateTeacher("student1", "classroom-pass"));
        });
        test("Sessions keep the role from the server and expire on logout", () -> {
            SessionManager sessions = new SessionManager();
            User student = new User("s9", "S Nine", Role.STUDENT, "");
            SessionManager.Session s = sessions.create(student, false);
            equal(Role.STUDENT, sessions.find(s.getToken()).getRole());
            check(sessions.find("forged-token") == null, "forged token accepted");
            check(!s.getToken().equals(sessions.create(student, false).getToken()), "token reused");
            sessions.remove(s.getToken());
            check(sessions.find(s.getToken()) == null, "still signed in");
        });
        test("Five wrong passwords lock the ID for a short time", () -> {
            SessionManager sessions = new SessionManager();
            for (int i = 0; i < 5; i++) {
                check(sessions.lockSecondsLeft("victim") == 0, "locked too early");
                sessions.recordFailure("victim");
            }
            check(sessions.lockSecondsLeft("VICTIM") > 0, "not locked");
            check(sessions.lockSecondsLeft("someone.else") == 0, "other ID locked");
            sessions.clearFailures("victim");
            check(sessions.lockSecondsLeft("victim") == 0, "still locked");
        });

        // ---------- questions created by teachers ----------

        test("Teacher questions are saved and loaded again after a restart", () -> {
            Path file = Files.createTempDirectory("tq").resolve("teacher-questions.txt");
            QuestionBank first = QuestionBank.load(Path.of("questions.txt"));
            first.useTeacherFile(file);
            first.addTeacherQuestion(new MultipleChoiceQuestion("New topic", Difficulty.HARD,
                    "Which operator means logical OR | in Java?", List.of("||", "&&", "!", "^"), 0, "Uses \\ and | on purpose."));
            first.addTeacherQuestion(new TrueFalseQuestion("New topic", Difficulty.EASY, "Java is typed.", true, "Yes."));
            equal(38, first.size());

            QuestionBank second = QuestionBank.load(Path.of("questions.txt"));
            second.useTeacherFile(file);
            equal(38, second.size());
            equal(2, second.teacherCreatedCount());
            check(second.getCategories().contains("New topic"), "new category missing");
            Question q = second.filter("New topic", "Hard").get(0);
            equal("Which operator means logical OR | in Java?", q.getText());
            equal("||", q.getOptions().get(q.getCorrectIndex()));
            equal("Uses \\ and | on purpose.", q.getExplanation());
            check(second.isTeacherCreated(q), "not marked as teacher question");
        });
        test("Duplicate teacher question is rejected", () -> {
            QuestionBank b = QuestionBank.load(Path.of("questions.txt"));
            Question dup = new TrueFalseQuestion("Java Basics", Difficulty.EASY,
                    "the MAIN method of a java application is declared static.", true, "x");
            throwsType(InvalidInputException.class, () -> b.addTeacherQuestion(dup));
        });
        test("Teacher question appears in a new quiz", () -> {
            QuestionBank b = QuestionBank.load(Path.of("questions.txt"));
            b.addTeacherQuestion(new TrueFalseQuestion("Only mine", Difficulty.MEDIUM, "Statement?", false, "No."));
            QuizManager m = new QuizManager(b, 30, 40);
            Quiz quiz = m.startQuiz("s1", "Only mine", "All", 5);
            equal(1, quiz.getQuestions().size());
            m.shutdown();
        });

        // ---------- quizzes belong to students ----------

        QuizManager owned = new QuizManager(bank, 30, 40);
        test("A quiz can only be opened by the student who started it", () -> {
            Quiz quiz = owned.startQuiz("alice", "All", "All", 5);
            equal(quiz, owned.getQuiz(quiz.getId(), "alice"));
            equal(quiz, owned.getQuiz(quiz.getId(), "ALICE"));
            throwsType(QuizNotFoundException.class, () -> owned.getQuiz(quiz.getId(), "bob"));
            throwsType(QuizNotFoundException.class, () -> owned.getQuiz(quiz.getId(), ""));
            throwsType(QuizNotFoundException.class, () -> owned.getQuiz(quiz.getId(), null));
        });
        test("A student can have only one quiz running at a time", () -> {
            owned.startQuiz("carol", "All", "All", 5);
            throwsType(InvalidInputException.class, () -> owned.startQuiz("carol", "All", "All", 5));
            check(owned.findActiveQuiz("carol") != null, "active quiz not found");
            check(owned.findActiveQuiz("nobody") == null, "unexpected quiz");
        });
        owned.shutdown();

        test("A finished attempt is saved with the student and reloaded with the same score", () -> {
            Path file = Files.createTempDirectory("attempts").resolve("attempts.txt");
            AttemptStore store = AttemptStore.open(file);
            QuestionBank b = QuestionBank.load(Path.of("questions.txt"));
            b.addTeacherQuestion(new TrueFalseQuestion("Pipes", Difficulty.EASY, "A | B?", true, "Has | and \\ inside."));
            QuizManager m = new QuizManager(b, store, 30, 40);
            Quiz quiz = m.startQuiz("dave", "Pipes", "All", 5);
            quiz.answer(0, 0);
            Result live = quiz.submit();
            equal(1, store.size());

            AttemptStore reloaded = AttemptStore.open(file);
            equal(1, reloaded.size());
            Attempt a = reloaded.find(quiz.getId());
            equal("dave", a.getStudentId());
            equal("Pipes", a.getCategory());
            equal(live.getMarksObtained(), a.getResult().getMarksObtained());
            equal(live.getPercentage(), a.getResult().getPercentage());
            equal("Has | and \\ inside.", a.getResult().getReviews().get(0).getQuestion().getExplanation());
            equal(0, reloaded.forStudent("erin").size());
            equal(1, reloaded.forStudent("DAVE").size());
            m.shutdown();
        });
        test("Auto-submitted attempts are saved too and keep their status", () -> {
            Path file = Files.createTempDirectory("attempts").resolve("attempts.txt");
            AttemptStore store = AttemptStore.open(file);
            QuizManager m = new QuizManager(bank, store, 1, 40);
            Quiz quiz = m.startQuiz("frank", "All", "All", 5);
            Thread.sleep(5600);
            equal(1, store.size());
            check(AttemptStore.open(file).find(quiz.getId()).getResult().isAutoSubmitted(), "status lost");
            m.shutdown();
        });
        test("A half-written attempt at the end of the file is ignored", () -> {
            Path file = Files.createTempFile("attempts", ".txt");
            Files.writeString(file, "ATTEMPT|x|y|1|2|0|3|40|All|All|5\nANS|0|TF|C|Easy|T|True|e\n", StandardCharsets.UTF_8);
            equal(0, AttemptStore.open(file).size());
        });

        System.out.println();
        System.out.println("Tests passed: " + passed + ", failed: " + failed);
        System.exit(failed == 0 ? 0 : 1);
    }

    private static int studentNumber;

    /** A different student name every time, because one student can run only one quiz at a time. */
    private static String student() {
        return "student" + (++studentNumber);
    }

    private static Question mcq(Difficulty d) {
        return new MultipleChoiceQuestion("C", d, "Q", List.of("a", "b", "c", "d"), 0, "");
    }

    /** Three questions worth 1, 2 and 3 marks; option 0 is always correct; 10 seconds. */
    private static Quiz quiz(AtomicLong now) {
        return new Quiz("test", List.of(mcq(Difficulty.EASY), mcq(Difficulty.MEDIUM),
                mcq(Difficulty.HARD)), new TimerManager(10_000, now::get), 40);
    }

    private static void test(String name, Body body) {
        try {
            body.run();
            passed++;
            System.out.println("PASS  " + name);
        } catch (Throwable e) {
            failed++;
            System.out.println("FAIL  " + name + " -> " + e);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void equal(Object expected, Object actual) {
        check(expected.equals(actual), "expected " + expected + " but was " + actual);
    }

    private static void throwsType(Class<? extends Exception> type, Body body) {
        try {
            body.run();
        } catch (Exception e) {
            check(type.isInstance(e), "expected " + type.getSimpleName() + " but got " + e);
            return;
        }
        throw new AssertionError("expected " + type.getSimpleName());
    }
}
