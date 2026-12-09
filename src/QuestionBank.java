import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The questions students are quizzed on. The built-in questions come from questions.txt.
 * Questions added by a teacher are saved in a second file, in the same line format, and
 * are loaded again every time the application starts.
 * Each line is TYPE|Category|Difficulty|Question|options...|answer|explanation
 */
public class QuestionBank {

    /** Filter value that matches every category or difficulty. */
    public static final String ALL = "All";

    private final List<Question> questions = new CopyOnWriteArrayList<>();
    private final Set<Question> teacherCreated = ConcurrentHashMap.newKeySet();
    private volatile Path teacherFile;

    public QuestionBank(List<Question> questions) {
        if (questions == null || questions.isEmpty()) {
            throw new IllegalArgumentException("The question bank is empty");
        }
        this.questions.addAll(questions);
    }

    public static QuestionBank load(Path file) throws IOException {
        List<Question> loaded = readFile(file);
        if (loaded.isEmpty()) {
            throw new IOException("No questions found in " + file);
        }
        return new QuestionBank(loaded);
    }

    private static List<Question> readFile(Path file) throws IOException {
        List<Question> loaded = new ArrayList<>();
        List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            try {
                loaded.add(parseLine(line));
            } catch (IllegalArgumentException e) {
                throw new IOException(file.getFileName() + ", line " + (i + 1)
                        + ": " + e.getMessage(), e);
            }
        }
        return loaded;
    }

    /**
     * Adds the questions that teachers created earlier and remembers the file,
     * so that questions created from now on are saved there. The file may not exist yet.
     */
    public void useTeacherFile(Path file) throws IOException {
        if (Files.exists(file)) {
            for (Question q : readFile(file)) {
                questions.add(q);
                teacherCreated.add(q);
            }
        }
        teacherFile = file;
    }

    /**
     * Saves a new question and makes it available to quizzes straight away.
     * The write happens first, so a question that could not be saved is never offered to students.
     */
    public synchronized void addTeacherQuestion(Question question)
            throws InvalidInputException, IOException {
        String text = normalise(question.getText());
        for (Question existing : questions) {
            if (normalise(existing.getText()).equals(text)
                    && existing.getCategory().equalsIgnoreCase(question.getCategory())) {
                throw new InvalidInputException("This question already exists in that category");
            }
        }
        Path file = teacherFile;
        if (file != null) {
            Storage.append(file, question.toRecord() + System.lineSeparator());
        }
        questions.add(question);
        teacherCreated.add(question);
    }

    private static String normalise(String text) {
        return text.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    public boolean isTeacherCreated(Question question) {
        return teacherCreated.contains(question);
    }

    /** Parses one line of a question file. A | inside a field is written as \| */
    public static Question parseLine(String line) {
        List<String> fields = RecordFormat.split(line);
        String[] parts = fields.toArray(new String[0]);
        for (int i = 0; i < parts.length; i++) {
            parts[i] = parts[i].trim();
        }
        if (parts.length < 6) {
            throw new IllegalArgumentException("Too few fields");
        }
        Difficulty difficulty;
        try {
            difficulty = Difficulty.valueOf(parts[2].toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown difficulty: " + parts[2]);
        }

        if (parts[0].equals("MCQ")) {
            if (parts.length != 10) {
                throw new IllegalArgumentException("An MCQ line needs 10 fields");
            }
            List<String> options = List.of(parts).subList(4, 8);
            int answer = "ABCD".indexOf(parts[8]);
            if (parts[8].length() != 1 || answer < 0) {
                throw new IllegalArgumentException("The answer must be A, B, C or D");
            }
            return new MultipleChoiceQuestion(parts[1], difficulty, parts[3],
                    options, answer, parts[9]);
        }
        if (parts[0].equals("TF")) {
            if (parts.length != 6) {
                throw new IllegalArgumentException("A TF line needs 6 fields");
            }
            if (!parts[4].equalsIgnoreCase("true") && !parts[4].equalsIgnoreCase("false")) {
                throw new IllegalArgumentException("The answer must be True or False");
            }
            return new TrueFalseQuestion(parts[1], difficulty, parts[3],
                    Boolean.parseBoolean(parts[4]), parts[5]);
        }
        throw new IllegalArgumentException("Unknown question type: " + parts[0]);
    }

    /** Questions that match both filters. */
    public List<Question> filter(String category, String difficulty) {
        List<Question> matches = new ArrayList<>();
        for (Question q : questions) {
            boolean categoryMatches = ALL.equals(category) || q.getCategory().equals(category);
            boolean difficultyMatches = ALL.equals(difficulty)
                    || q.getDifficulty().getLabel().equals(difficulty);
            if (categoryMatches && difficultyMatches) {
                matches.add(q);
            }
        }
        return Collections.unmodifiableList(matches);
    }

    public List<Question> all() {
        return Collections.unmodifiableList(new ArrayList<>(questions));
    }

    public Set<String> getCategories() {
        Set<String> categories = new LinkedHashSet<>();
        for (Question q : questions) {
            categories.add(q.getCategory());
        }
        return categories;
    }

    public int size() {
        return questions.size();
    }

    public int teacherCreatedCount() {
        return teacherCreated.size();
    }
}
