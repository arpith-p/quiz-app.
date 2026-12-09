
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/**
 * One quiz attempt by one student: its questions, the selected answers, its timer and,
 * after submission, its result. Methods are synchronized because the web
 * server and the auto-submit task run on different threads.
 */
public class Quiz {

    private final String id;
    private final String ownerId;
    private final String category;
    private final String difficulty;
    private final int requestedCount;
    private final long startedAtMillis = System.currentTimeMillis();
    private final List<Question> questions;
    private final int[] answers;
    private final TimerManager timer;
    private final int passPercentage;
    private final Consumer<Quiz> onFinished;
    private Result result;
    private long finishedAtMillis;

    /** Quiz without an owner or a finish listener, as used by the unit tests. */
    public Quiz(String id, List<Question> questions, TimerManager timer, int passPercentage) {
        this(id, "", QuestionBank.ALL, QuestionBank.ALL, questions.size(),
                questions, timer, passPercentage, null);
    }

    /**
     * @param ownerId    ID of the student who took the quiz; nobody else may open it
     * @param onFinished called once, as soon as the result exists (used to save the attempt)
     */
    public Quiz(String id, String ownerId, String category, String difficulty, int requestedCount,
                List<Question> questions, TimerManager timer, int passPercentage,
                Consumer<Quiz> onFinished) {
        if (questions == null || questions.isEmpty()) {
            throw new IllegalArgumentException("A quiz needs at least one question");
        }
        this.id = id;
        this.ownerId = ownerId;
        this.category = category;
        this.difficulty = difficulty;
        this.requestedCount = requestedCount;
        this.questions = List.copyOf(questions);
        this.answers = new int[questions.size()];
        Arrays.fill(answers, Result.NOT_ANSWERED);
        this.timer = timer;
        this.passPercentage = passPercentage;
        this.onFinished = onFinished;
        timer.start();
    }

    /** Saves, changes or clears (option -1) the answer to one question. */
    public synchronized void answer(int questionIndex, int optionIndex)
            throws InvalidInputException, QuizClosedException {
        submitIfExpired();
        if (result != null) {
            throw new QuizClosedException(result.isAutoSubmitted()
                    ? "Time is over. The quiz was submitted automatically."
                    : "This quiz has already been submitted.");
        }
        if (questionIndex < 0 || questionIndex >= questions.size()) {
            throw new InvalidInputException("There is no question number " + (questionIndex + 1));
        }
        if (optionIndex != Result.NOT_ANSWERED
                && !questions.get(questionIndex).isValidOption(optionIndex)) {
            throw new InvalidInputException("The selected option does not exist");
        }
        answers[questionIndex] = optionIndex;
    }

    /** Submits the quiz. Submitting twice returns the same result. */
    public synchronized Result submit() {
        submitIfExpired();
        if (result == null) {
            finish(false);
        }
        return result;
    }

    /** Submits the quiz automatically if its time has run out. */
    public synchronized void submitIfExpired() {
        if (result == null && timer.isExpired()) {
            finish(true);
        }
    }

    private void finish(boolean automatic) {
        timer.stop();
        result = Result.evaluate(questions, answers, passPercentage,
                automatic, timer.getElapsedMillis());
        finishedAtMillis = System.currentTimeMillis();
        if (onFinished != null) {
            try {
                onFinished.accept(this);
            } catch (RuntimeException e) {
                // The result is still available to the student even if saving it failed.
                System.err.println("Could not save the attempt: " + e.getMessage());
            }
        }
    }

    public synchronized boolean isSubmitted() {
        submitIfExpired();
        return result != null;
    }

    /** The result, or null while the quiz is still running. */
    public synchronized Result getResult() {
        submitIfExpired();
        return result;
    }

    public synchronized int[] getAnswers() {
        return answers.clone();
    }

    public synchronized int getAnsweredCount() {
        int count = 0;
        for (int answer : answers) {
            if (answer != Result.NOT_ANSWERED) {
                count++;
            }
        }
        return count;
    }

    public String getOwnerId() {
        return ownerId;
    }

    public String getCategory() {
        return category;
    }

    public String getDifficulty() {
        return difficulty;
    }

    public int getRequestedCount() {
        return requestedCount;
    }

    public long getStartedAtMillis() {
        return startedAtMillis;
    }

    public synchronized long getFinishedAtMillis() {
        return finishedAtMillis;
    }

    public int getPassPercentage() {
        return passPercentage;
    }

    public long getRemainingMillis() {
        return timer.getRemainingMillis();
    }

    public long getDurationMillis() {
        return timer.getDurationMillis();
    }

    public String getId() {
        return id;
    }

    public List<Question> getQuestions() {
        return questions;
    }
}
