
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Creates quizzes for students, keeps track of them and schedules their automatic submission.
 * A quiz can only be reached by the student who started it.
 */
public class QuizManager {

    /** Question counts offered to the user. */
    public static final int[] COUNT_CHOICES = {5, 10, 15, 20};

    private static final long KEEP_AFTER_END_MILLIS = TimeUnit.HOURS.toMillis(2);

    private final QuestionBank bank;
    private final AttemptStore attempts;
    private final int secondsPerQuestion;
    private final int passPercentage;
    private final Random random = new Random();
    private final Map<String, Quiz> quizzes = new ConcurrentHashMap<>();
    private final Map<String, Long> createdAt = new ConcurrentHashMap<>();
    private final ScheduledExecutorService scheduler =
            Executors.newSingleThreadScheduledExecutor(task -> {
                Thread thread = new Thread(task, "auto-submit");
                thread.setDaemon(true);
                return thread;
            });

    public QuizManager(QuestionBank bank, int secondsPerQuestion, int passPercentage) {
        this(bank, null, secondsPerQuestion, passPercentage);
    }

    /** @param attempts where finished attempts are saved; may be null (used by some tests) */
    public QuizManager(QuestionBank bank, AttemptStore attempts, int secondsPerQuestion,
                       int passPercentage) {
        if (secondsPerQuestion <= 0) {
            throw new IllegalArgumentException("Seconds per question must be positive");
        }
        if (passPercentage < 0 || passPercentage > 100) {
            throw new IllegalArgumentException("Pass percentage must be between 0 and 100");
        }
        this.bank = bank;
        this.attempts = attempts;
        this.secondsPerQuestion = secondsPerQuestion;
        this.passPercentage = passPercentage;
    }

    /** Questions that a quiz with these settings can draw from, after validation. */
    public List<Question> findCandidates(String category, String difficulty)
            throws InvalidInputException {
        if (!QuestionBank.ALL.equals(category) && !bank.getCategories().contains(category)) {
            throw new InvalidInputException("Unknown category");
        }
        if (!QuestionBank.ALL.equals(difficulty) && !isDifficulty(difficulty)) {
            throw new InvalidInputException("Unknown difficulty level");
        }
        return bank.filter(category, difficulty);
    }

    private boolean isDifficulty(String label) {
        for (Difficulty d : Difficulty.values()) {
            if (d.getLabel().equals(label)) {
                return true;
            }
        }
        return false;
    }

    public int validateCount(int count) throws InvalidInputException {
        for (int choice : COUNT_CHOICES) {
            if (choice == count) {
                return count;
            }
        }
        throw new InvalidInputException("Number of questions must be 5, 10, 15 or 20");
    }

    /**
     * Picks random questions for a student, starts the timer and schedules auto submission.
     * A student can have only one quiz running at a time.
     */
    public synchronized Quiz startQuiz(String ownerId, String category, String difficulty, int count)
            throws InvalidInputException {
        if (ownerId == null || ownerId.isBlank()) {
            throw new InvalidInputException("A quiz must belong to a student");
        }
        if (findActiveQuiz(ownerId) != null) {
            throw new InvalidInputException("You already have a quiz in progress. Finish it first.");
        }
        validateCount(count);
        List<Question> pool = new ArrayList<>(findCandidates(category, difficulty));
        if (pool.isEmpty()) {
            throw new InvalidInputException("No questions match this selection");
        }
        Collections.shuffle(pool, random);

        List<Question> selected = new ArrayList<>();
        for (int i = 0; i < Math.min(count, pool.size()); i++) {
            selected.add(pool.get(i).prepareForAttempt(random));
        }

        removeOldQuizzes();
        String id = UUID.randomUUID().toString();
        long duration = getDurationMillis(selected.size());
        Quiz quiz = new Quiz(id, ownerId, category, difficulty, count, selected,
                new TimerManager(duration), passPercentage, this::saveAttempt);
        quizzes.put(id, quiz);
        createdAt.put(id, System.currentTimeMillis());
        scheduleAutoSubmit(quiz, duration);
        return quiz;
    }

    private void scheduleAutoSubmit(Quiz quiz, long delayMillis) {
        scheduler.schedule(() -> {
            quiz.submitIfExpired();
            // If the task woke up slightly early, try again for the time that is left.
            if (!quiz.isSubmitted()) {
                scheduleAutoSubmit(quiz, quiz.getRemainingMillis() + 1);
            }
        }, delayMillis, TimeUnit.MILLISECONDS);
    }

    private void saveAttempt(Quiz quiz) {
        if (attempts == null) {
            return;
        }
        try {
            attempts.record(Attempt.of(quiz));
        } catch (java.io.IOException e) {
            System.err.println("Could not write the attempt to disk: " + e.getMessage());
        }
    }

    /**
     * The quiz with this id, but only if it belongs to the given student. A quiz of another
     * student is reported as not found, so its existence is not revealed either.
     */
    public Quiz getQuiz(String id, String ownerId) throws QuizNotFoundException {
        Quiz quiz = id == null ? null : quizzes.get(id);
        if (quiz == null || ownerId == null || !quiz.getOwnerId().equalsIgnoreCase(ownerId)) {
            throw new QuizNotFoundException("Quiz not found. Please start a new quiz.");
        }
        return quiz;
    }

    /** The student's quiz that is still running, or null. */
    public Quiz findActiveQuiz(String ownerId) {
        for (Quiz quiz : quizzes.values()) {
            if (quiz.getOwnerId().equalsIgnoreCase(ownerId) && !quiz.isSubmitted()) {
                return quiz;
            }
        }
        return null;
    }

    /** Every quiz that is running now, for the teacher's live view. */
    public List<Quiz> activeQuizzes() {
        List<Quiz> active = new ArrayList<>();
        for (Quiz quiz : quizzes.values()) {
            if (!quiz.isSubmitted()) {
                active.add(quiz);
            }
        }
        active.sort((a, b) -> Long.compare(b.getStartedAtMillis(), a.getStartedAtMillis()));
        return active;
    }

    private void removeOldQuizzes() {
        long now = System.currentTimeMillis();
        createdAt.entrySet().removeIf(entry -> {
            Quiz quiz = quizzes.get(entry.getKey());
            boolean old = quiz == null
                    || now - entry.getValue() > quiz.getDurationMillis() + KEEP_AFTER_END_MILLIS;
            if (old) {
                quizzes.remove(entry.getKey());
            }
            return old;
        });
    }

    public long getDurationMillis(int questionCount) {
        return questionCount * secondsPerQuestion * 1000L;
    }

    public QuestionBank getBank() {
        return bank;
    }

    public int getSecondsPerQuestion() {
        return secondsPerQuestion;
    }

    public int getPassPercentage() {
        return passPercentage;
    }

    public void shutdown() {
        scheduler.shutdownNow();
    }
}
