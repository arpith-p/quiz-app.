package quizapp.model;

/** Outcome of one question after evaluation. */
public class QuestionReview {

    public enum Status { CORRECT, INCORRECT, UNANSWERED }

    private final Question question;
    private final int selectedIndex;
    private final Status status;

    public QuestionReview(Question question, int selectedIndex, Status status) {
        this.question = question;
        this.selectedIndex = selectedIndex;
        this.status = status;
    }

    public Question getQuestion() {
        return question;
    }

    public int getSelectedIndex() {
        return selectedIndex;
    }

    public Status getStatus() {
        return status;
    }
}
