package quizapp.model;

/** Difficulty level of a question. Harder questions carry more marks. */
public enum Difficulty {
    EASY("Easy", 1),
    MEDIUM("Medium", 2),
    HARD("Hard", 3);

    private final String label;
    private final int marks;

    Difficulty(String label, int marks) {
        this.label = label;
        this.marks = marks;
    }

    public String getLabel() {
        return label;
    }

    public int getMarks() {
        return marks;
    }
}
