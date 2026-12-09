/** A finished quiz attempt by one student. Immutable, so it can be shown to many pages safely. */
public class Attempt {

    private final String id;
    private final String studentId;
    private final long startedAtMillis;
    private final long submittedAtMillis;
    private final String category;
    private final String difficulty;
    private final int requestedCount;
    private final Result result;

    public Attempt(String id, String studentId, long startedAtMillis, long submittedAtMillis,
                   String category, String difficulty, int requestedCount, Result result) {
        this.id = id;
        this.studentId = studentId;
        this.startedAtMillis = startedAtMillis;
        this.submittedAtMillis = submittedAtMillis;
        this.category = category;
        this.difficulty = difficulty;
        this.requestedCount = requestedCount;
        this.result = result;
    }

    public static Attempt of(Quiz quiz) {
        return new Attempt(quiz.getId(), quiz.getOwnerId(), quiz.getStartedAtMillis(),
                quiz.getFinishedAtMillis(), quiz.getCategory(), quiz.getDifficulty(),
                quiz.getRequestedCount(), quiz.getResult());
    }

    public String getId() {
        return id;
    }

    public String getStudentId() {
        return studentId;
    }

    public long getStartedAtMillis() {
        return startedAtMillis;
    }

    public long getSubmittedAtMillis() {
        return submittedAtMillis;
    }

    public String getCategory() {
        return category;
    }

    public String getDifficulty() {
        return difficulty;
    }

    public int getRequestedCount() {
        return requestedCount;
    }

    public Result getResult() {
        return result;
    }

    /** Status shown to the teacher and the student. */
    public String getStatusLabel() {
        return result.isAutoSubmitted() ? "Auto-submitted (time expired)" : "Submitted";
    }
}
