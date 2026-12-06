package quizapp.exception;

/** Base class for all errors that the quiz application reports to the user. */
public abstract class QuizException extends Exception {

    private static final long serialVersionUID = 1L;

    protected QuizException(String message) {
        super(message);
    }

    /** HTTP status code that the web layer sends for this kind of error. */
    public abstract int getStatusCode();
}
