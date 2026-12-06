package quizapp.exception;

/** Thrown when a request contains a missing or unacceptable value. */
public class InvalidInputException extends QuizException {

    private static final long serialVersionUID = 1L;

    public InvalidInputException(String message) {
        super(message);
    }

    @Override
    public int getStatusCode() {
        return 400;
    }
}
