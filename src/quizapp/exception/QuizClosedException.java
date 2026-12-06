package quizapp.exception;

/** Thrown when an answer arrives after the quiz is submitted or the time is over. */
public class QuizClosedException extends QuizException {

    private static final long serialVersionUID = 1L;

    public QuizClosedException(String message) {
        super(message);
    }

    @Override
    public int getStatusCode() {
        return 409;
    }
}
