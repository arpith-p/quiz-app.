package quizapp;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicLong;

import quizapp.exception.InvalidInputException;
import quizapp.exception.QuizClosedException;
import quizapp.exception.QuizNotFoundException;
import quizapp.model.Difficulty;
import quizapp.model.MultipleChoiceQuestion;
import quizapp.model.Question;
import quizapp.model.Quiz;
import quizapp.model.Result;
import quizapp.model.TrueFalseQuestion;
import quizapp.service.QuestionBank;
import quizapp.service.QuizManager;
import quizapp.service.TimerManager;

/** Dependency free tests for the Java logic. Run with test.sh or test.bat. */
public class TestRunner {

    private interface Body {
        void run() throws Exception;
    }

    private static int passed;
    private static int failed;

    public static void main(String[] args) throws Exception {
        QuestionBank bank = QuestionBank.load(Path.of("data", "questions.txt"));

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
            Quiz quiz = manager.startQuiz("All", "All", 20);
            equal(20, quiz.getQuestions().size());
            equal(20L, quiz.getQuestions().stream().map(Question::getText).distinct().count());
            equal(20_000L, quiz.getDurationMillis());
        });
        test("Question order is randomised", () -> {
            List<String> orders = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                orders.add(manager.startQuiz("All", "All", 10).getQuestions().stream()
                        .map(Question::getText).toList().toString());
            }
            check(orders.stream().distinct().count() > 1, "always the same order");
        });
        test("Short pool gives a shorter quiz", () ->
                equal(3, manager.startQuiz("Java Basics", "Hard", 10).getQuestions().size()));
        test("Manager rejects invalid settings", () -> {
            throwsType(InvalidInputException.class, () -> manager.startQuiz("History", "All", 5));
            throwsType(InvalidInputException.class, () -> manager.startQuiz("All", "Extreme", 5));
            throwsType(InvalidInputException.class, () -> manager.startQuiz("All", "All", 0));
            throwsType(InvalidInputException.class, () -> manager.startQuiz("All", "All", 1000));
            throwsType(QuizNotFoundException.class, () -> manager.getQuiz("nope"));
            throwsType(QuizNotFoundException.class, () -> manager.getQuiz(null));
        });
        test("Scheduler submits a real quiz after its time (5 seconds)", () -> {
            Quiz quiz = manager.startQuiz("All", "All", 5);
            Thread.sleep(5400);
            equal(0L, quiz.getRemainingMillis());
            check(quiz.getResult().isAutoSubmitted(), "not automatic");
        });
        manager.shutdown();

        System.out.println();
        System.out.println("Tests passed: " + passed + ", failed: " + failed);
        System.exit(failed == 0 ? 0 : 1);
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
