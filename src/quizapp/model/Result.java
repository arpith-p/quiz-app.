package quizapp.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Immutable result of a submitted quiz. */
public class Result {

    /** Value stored in the answer array for a question that was not answered. */
    public static final int NOT_ANSWERED = -1;

    private final List<QuestionReview> reviews;
    private final int correct;
    private final int incorrect;
    private final int unanswered;
    private final int marksObtained;
    private final int totalMarks;
    private final int passPercentage;
    private final boolean autoSubmitted;
    private final long timeTakenMillis;

    private Result(List<QuestionReview> reviews, int correct, int incorrect, int unanswered,
                   int marksObtained, int totalMarks, int passPercentage,
                   boolean autoSubmitted, long timeTakenMillis) {
        this.reviews = Collections.unmodifiableList(reviews);
        this.correct = correct;
        this.incorrect = incorrect;
        this.unanswered = unanswered;
        this.marksObtained = marksObtained;
        this.totalMarks = totalMarks;
        this.passPercentage = passPercentage;
        this.autoSubmitted = autoSubmitted;
        this.timeTakenMillis = timeTakenMillis;
    }

    /** Compares every selected answer with the correct one and totals the marks. */
    public static Result evaluate(List<Question> questions, int[] answers, int passPercentage,
                                  boolean autoSubmitted, long timeTakenMillis) {
        List<QuestionReview> reviews = new ArrayList<>();
        int correct = 0;
        int incorrect = 0;
        int unanswered = 0;
        int marksObtained = 0;
        int totalMarks = 0;

        for (int i = 0; i < questions.size(); i++) {
            Question question = questions.get(i);
            int selected = answers[i];
            totalMarks += question.getMarks();

            QuestionReview.Status status;
            if (selected == NOT_ANSWERED) {
                status = QuestionReview.Status.UNANSWERED;
                unanswered++;
            } else if (question.isCorrect(selected)) {
                status = QuestionReview.Status.CORRECT;
                correct++;
                marksObtained += question.getMarks();
            } else {
                status = QuestionReview.Status.INCORRECT;
                incorrect++;
            }
            reviews.add(new QuestionReview(question, selected, status));
        }
        return new Result(reviews, correct, incorrect, unanswered, marksObtained,
                totalMarks, passPercentage, autoSubmitted, timeTakenMillis);
    }

    /** Percentage of marks obtained, rounded to two decimal places. */
    public double getPercentage() {
        if (totalMarks == 0) {
            return 0.0;
        }
        return Math.round(marksObtained * 10000.0 / totalMarks) / 100.0;
    }

    public boolean isPassed() {
        // Integer arithmetic avoids rounding a score such as 39.999 up to a pass.
        return totalMarks > 0 && marksObtained * 100 >= passPercentage * totalMarks;
    }

    public List<QuestionReview> getReviews() {
        return reviews;
    }

    public int getTotalQuestions() {
        return reviews.size();
    }

    public int getCorrect() {
        return correct;
    }

    public int getIncorrect() {
        return incorrect;
    }

    public int getUnanswered() {
        return unanswered;
    }

    public int getMarksObtained() {
        return marksObtained;
    }

    public int getTotalMarks() {
        return totalMarks;
    }

    public int getPassPercentage() {
        return passPercentage;
    }

    public boolean isAutoSubmitted() {
        return autoSubmitted;
    }

    public long getTimeTakenMillis() {
        return timeTakenMillis;
    }
}
