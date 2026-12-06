package quizapp.model;

import java.util.List;
import java.util.Random;

/** Question answered with True or False. The two options keep a fixed order. */
public class TrueFalseQuestion extends Question {

    public TrueFalseQuestion(String category, Difficulty difficulty, String text,
                             boolean correctAnswer, String explanation) {
        super(category, difficulty, text, List.of("True", "False"),
                correctAnswer ? 0 : 1, explanation);
    }

    @Override
    public String getTypeLabel() {
        return "True or false";
    }

    @Override
    public Question prepareForAttempt(Random random) {
        return this;
    }
}
