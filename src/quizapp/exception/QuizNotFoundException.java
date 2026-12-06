package quizapp.exception;

/** Thrown when the given quiz id does not match any quiz on the server. */
public class QuizNotFoundException extends QuizException {

    private static final long serialVersionUID = 1L;

    public QuizNotFoundException(String message) {
        super(message);
    }

    @Override
    public int getStatusCode() {
        return 404;
    }
}
