import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Every finished attempt, kept in memory and saved to a text file so that results
 * are still there after a restart. An attempt is saved as a block of lines:
 *
 *   ATTEMPT|id|studentId|startedAt|submittedAt|auto(0/1)|timeTakenMillis|passPercentage|category|difficulty|requestedCount
 *   ANS|selectedOptionIndex|<the question in questions.txt format>      (one line per question)
 *   END
 *
 * The questions are saved with the attempt, because options are shuffled for every attempt and
 * the question bank can change later. The score is calculated again on loading with the same
 * Result.evaluate code that marked the quiz, so the file only holds what the student chose.
 */
public class AttemptStore {

    private final Path file;
    private final List<Attempt> attempts = new CopyOnWriteArrayList<>();

    public AttemptStore(Path file) {
        this.file = file;
    }

    public static AttemptStore open(Path file) throws IOException {
        AttemptStore store = new AttemptStore(file);
        if (Files.exists(file)) {
            store.read();
        }
        return store;
    }

    /** Keeps the attempt in memory first, then saves it. Throws if the file could not be written. */
    public synchronized void record(Attempt attempt) throws IOException {
        attempts.add(attempt);
        if (file == null) {
            return;
        }
        StringBuilder block = new StringBuilder();
        Result r = attempt.getResult();
        block.append(RecordFormat.join(List.of("ATTEMPT", attempt.getId(), attempt.getStudentId(),
                String.valueOf(attempt.getStartedAtMillis()), String.valueOf(attempt.getSubmittedAtMillis()),
                r.isAutoSubmitted() ? "1" : "0", String.valueOf(r.getTimeTakenMillis()),
                String.valueOf(r.getPassPercentage()), attempt.getCategory(), attempt.getDifficulty(),
                String.valueOf(attempt.getRequestedCount())))).append('\n');
        for (QuestionReview review : r.getReviews()) {
            block.append("ANS|").append(review.getSelectedIndex()).append('|')
                    .append(review.getQuestion().toRecord()).append('\n');
        }
        block.append("END\n");
        // One write per attempt, so a crash cannot leave a half-written block that looks complete.
        Storage.append(file, block.toString());
    }

    /** All attempts, newest first. */
    public List<Attempt> all() {
        List<Attempt> copy = new ArrayList<>(attempts);
        copy.sort((a, b) -> Long.compare(b.getSubmittedAtMillis(), a.getSubmittedAtMillis()));
        return Collections.unmodifiableList(copy);
    }

    public List<Attempt> forStudent(String studentId) {
        List<Attempt> own = new ArrayList<>();
        for (Attempt attempt : all()) {
            if (attempt.getStudentId().equalsIgnoreCase(studentId)) {
                own.add(attempt);
            }
        }
        return own;
    }

    public Attempt find(String id) {
        for (Attempt attempt : attempts) {
            if (attempt.getId().equals(id)) {
                return attempt;
            }
        }
        return null;
    }

    public int size() {
        return attempts.size();
    }

    // ---------- loading ----------

    private void read() throws IOException {
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        List<String> header = null;
        List<Question> questions = new ArrayList<>();
        List<Integer> answers = new ArrayList<>();
        int startLine = 0;

        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.startsWith("ATTEMPT|")) {
                header = RecordFormat.split(line);   // an unfinished block before this one is dropped
                questions.clear();
                answers.clear();
                startLine = i + 1;
            } else if (header != null && line.startsWith("ANS|")) {
                int second = line.indexOf('|', 4);
                try {
                    answers.add(Integer.parseInt(line.substring(4, second)));
                    questions.add(QuestionBank.parseLine(line.substring(second + 1)));
                } catch (RuntimeException e) {
                    System.err.println("Skipping a damaged attempt near line " + (i + 1) + " of " + file);
                    header = null;
                }
            } else if (header != null && line.equals("END")) {
                try {
                    attempts.add(build(header, questions, answers));
                } catch (RuntimeException e) {
                    System.err.println("Skipping a damaged attempt at line " + startLine + " of " + file);
                }
                header = null;
            }
        }
        if (header != null) {
            System.err.println("Ignoring an unfinished attempt at the end of " + file);
        }
    }

    private static Attempt build(List<String> h, List<Question> questions, List<Integer> saved) {
        if (h.size() != 11 || questions.isEmpty()) {
            throw new IllegalArgumentException("Wrong attempt header");
        }
        int[] answers = new int[saved.size()];
        for (int i = 0; i < answers.length; i++) {
            answers[i] = saved.get(i);
            if (answers[i] != Result.NOT_ANSWERED && !questions.get(i).isValidOption(answers[i])) {
                throw new IllegalArgumentException("Answer outside the options");
            }
        }
        Result result = Result.evaluate(questions, answers, Integer.parseInt(h.get(7)),
                h.get(5).equals("1"), Long.parseLong(h.get(6)));
        return new Attempt(h.get(1), h.get(2), Long.parseLong(h.get(3)), Long.parseLong(h.get(4)),
                h.get(8), h.get(9), Integer.parseInt(h.get(10)), result);
    }
}
