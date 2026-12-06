package quizapp.service;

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

import quizapp.exception.InvalidInputException;
import quizapp.exception.QuizNotFoundException;
import quizapp.model.Difficulty;
import quizapp.model.Question;
import quizapp.model.Quiz;

/** Creates quizzes, keeps track of them and schedules their automatic submission. */
public class QuizManager {

    /** Question counts offered to the user. */
    public static final int[] COUNT_CHOICES = {5, 10, 15, 20};

    private static final long KEEP_AFTER_END_MILLIS = TimeUnit.HOURS.toMillis(2);

    private final QuestionBank bank;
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
        if (secondsPerQuestion <= 0) {
            throw new IllegalArgumentException("Seconds per question must be positive");
        }
        if (passPercentage < 0 || passPercentage > 100) {
            throw new IllegalArgumentException("Pass percentage must be between 0 and 100");
        }
        this.bank = bank;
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

    /** Picks random questions, starts the timer and schedules auto submission. */
    public Quiz startQuiz(String category, String difficulty, int count)
            throws InvalidInputException {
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
        Quiz quiz = new Quiz(id, selected, new TimerManager(duration), passPercentage);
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

    public Quiz getQuiz(String id) throws QuizNotFoundException {
        Quiz quiz = id == null ? null : quizzes.get(id);
        if (quiz == null) {
            throw new QuizNotFoundException("Quiz not found. Please start a new quiz.");
        }
        return quiz;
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
