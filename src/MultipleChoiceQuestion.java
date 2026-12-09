
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Question with four options. The option order changes in every attempt. */
public class MultipleChoiceQuestion extends Question {

    public static final int OPTION_COUNT = 4;

    public MultipleChoiceQuestion(String category, Difficulty difficulty, String text,
                                  List<String> options, int correctIndex, String explanation) {
        super(category, difficulty, text, options, correctIndex, explanation);
        if (options.size() != OPTION_COUNT) {
            throw new IllegalArgumentException("A multiple choice question needs four options");
        }
    }

    @Override
    public String getTypeLabel() {
        return "Multiple choice";
    }

    @Override
    public String toRecord() {
        List<String> fields = new ArrayList<>();
        fields.add("MCQ");
        fields.add(getCategory());
        fields.add(getDifficulty().getLabel());
        fields.add(getText());
        fields.addAll(getOptions());
        fields.add(String.valueOf("ABCD".charAt(getCorrectIndex())));
        fields.add(getExplanation());
        return RecordFormat.join(fields);
    }

    @Override
    public Question prepareForAttempt(Random random) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < getOptions().size(); i++) {
            order.add(i);
        }
        Collections.shuffle(order, random);

        List<String> shuffled = new ArrayList<>();
        for (int originalIndex : order) {
            shuffled.add(getOptions().get(originalIndex));
        }
        return new MultipleChoiceQuestion(getCategory(), getDifficulty(), getText(),
                shuffled, order.indexOf(getCorrectIndex()), getExplanation());
    }
}
