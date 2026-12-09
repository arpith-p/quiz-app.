
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Abstract question. It holds the data common to every question type;
 * subclasses decide how their options behave.
 */
public abstract class Question {

    private final String category;
    private final Difficulty difficulty;
    private final String text;
    private final List<String> options;
    private final int correctIndex;
    private final String explanation;

    protected Question(String category, Difficulty difficulty, String text,
                       List<String> options, int correctIndex, String explanation) {
        if (category == null || category.isBlank() || text == null || text.isBlank()) {
            throw new IllegalArgumentException("Category and question text are required");
        }
        if (difficulty == null) {
            throw new IllegalArgumentException("Difficulty is required");
        }
        if (options == null || options.size() < 2) {
            throw new IllegalArgumentException("A question needs at least two options");
        }
        for (String option : options) {
            if (option == null || option.isBlank()) {
                throw new IllegalArgumentException("Options cannot be empty");
            }
        }
        if (correctIndex < 0 || correctIndex >= options.size()) {
            throw new IllegalArgumentException("Correct answer does not match any option");
        }
        this.category = category;
        this.difficulty = difficulty;
        this.text = text;
        this.options = Collections.unmodifiableList(new ArrayList<>(options));
        this.correctIndex = correctIndex;
        this.explanation = explanation == null ? "" : explanation;
    }

    /** Name of the question format, shown to the user. */
    public abstract String getTypeLabel();

    /** One line in the questions.txt format, so the question can be saved and read back. */
    public abstract String toRecord();

    /** Returns the version of this question to be used in one quiz attempt. */
    public abstract Question prepareForAttempt(Random random);

    public boolean isCorrect(int selectedIndex) {
        return selectedIndex == correctIndex;
    }

    public boolean isValidOption(int index) {
        return index >= 0 && index < options.size();
    }

    public int getMarks() {
        return difficulty.getMarks();
    }

    public String getCategory() {
        return category;
    }

    public Difficulty getDifficulty() {
        return difficulty;
    }

    public String getText() {
        return text;
    }

    public List<String> getOptions() {
        return options;
    }

    public int getCorrectIndex() {
        return correctIndex;
    }

    public String getExplanation() {
        return explanation;
    }
}
