package quizapp.model;

import java.util.Arrays;
import java.util.List;

import quizapp.exception.InvalidInputException;
import quizapp.exception.QuizClosedException;
import quizapp.service.TimerManager;

/**
 * One quiz attempt: its questions, the selected answers, its timer and,
 * after submission, its result. Methods are synchronized because the web
 * server and the auto-submit task run on different threads.
 */
public class Quiz {

    private final String id;
    private final List<Question> questions;
    private final int[] answers;
    private final TimerManager timer;
    private final int passPercentage;
    private Result result;

    public Quiz(String id, List<Question> questions, TimerManager timer, int passPercentage) {
        if (questions == null || questions.isEmpty()) {
            throw new IllegalArgumentException("A quiz needs at least one question");
        }
        this.id = id;
        this.questions = List.copyOf(questions);
        this.answers = new int[questions.size()];
        Arrays.fill(answers, Result.NOT_ANSWERED);
        this.timer = timer;
        this.passPercentage = passPercentage;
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
