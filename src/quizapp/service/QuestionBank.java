package quizapp.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import quizapp.model.Difficulty;
import quizapp.model.MultipleChoiceQuestion;
import quizapp.model.Question;
import quizapp.model.TrueFalseQuestion;

/**
 * Loads questions from a text file. Each line is
 * TYPE|Category|Difficulty|Question|options...|answer|explanation
 */
public class QuestionBank {

    /** Filter value that matches every category or difficulty. */
    public static final String ALL = "All";

    private final List<Question> questions;

    public QuestionBank(List<Question> questions) {
        if (questions == null || questions.isEmpty()) {
            throw new IllegalArgumentException("The question bank is empty");
        }
        this.questions = List.copyOf(questions);
    }

    public static QuestionBank load(Path file) throws IOException {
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
        if (loaded.isEmpty()) {
            throw new IOException("No questions found in " + file);
        }
        return new QuestionBank(loaded);
    }

    static Question parseLine(String line) {
        String[] parts = line.split("\\|", -1);
        for (int i = 0; i < parts.length; i++) {
            parts[i] = parts[i].trim();
        }
        if (parts.length < 6) {
            throw new IllegalArgumentException("Too few fields");
        }
        Difficulty difficulty = Difficulty.valueOf(parts[2].toUpperCase());

        if (parts[0].equals("MCQ")) {
            if (parts.length != 10) {
                throw new IllegalArgumentException("An MCQ line needs 10 fields");
            }
            List<String> options = Arrays.asList(parts).subList(4, 8);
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
}
