package quizapp.web;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

import quizapp.exception.InvalidInputException;
import quizapp.exception.QuizException;
import quizapp.model.Difficulty;
import quizapp.model.Question;
import quizapp.model.QuestionReview;
import quizapp.model.Quiz;
import quizapp.model.Result;
import quizapp.service.QuestionBank;
import quizapp.service.QuizManager;

/** Handles every request under /api and replies with JSON. */
public class ApiHandler implements HttpHandler {

    private static final int MAX_BODY_BYTES = 4096;

    private final QuizManager manager;

    public ApiHandler(QuizManager manager) {
        this.manager = manager;
    }

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            try {
                String path = exchange.getRequestURI().getPath();
                String method = exchange.getRequestMethod();
                Object body;
                switch (path) {
                    case "/api/options" -> {
                        requireMethod(method, "GET");
                        body = options();
                    }
                    case "/api/preview" -> {
                        requireMethod(method, "GET");
                        body = preview(parseForm(exchange.getRequestURI().getRawQuery()));
                    }
                    case "/api/quiz/start" -> {
                        requireMethod(method, "POST");
                        body = start(readForm(exchange));
                    }
                    case "/api/quiz/state" -> {
                        requireMethod(method, "GET");
                        Map<String, String> query = parseForm(exchange.getRequestURI().getRawQuery());
                        body = describe(manager.getQuiz(query.get("quizId")));
                    }
                    case "/api/quiz/answer" -> {
                        requireMethod(method, "POST");
                        body = answer(readForm(exchange));
                    }
                    case "/api/quiz/submit" -> {
                        requireMethod(method, "POST");
                        Quiz quiz = manager.getQuiz(readForm(exchange).get("quizId"));
                        quiz.submit();
                        body = describe(quiz);
                    }
                    default -> {
                        send(exchange, 404, error("Unknown address"));
                        return;
                    }
                }
                send(exchange, 200, body);
            } catch (QuizException e) {
                send(exchange, e.getStatusCode(), error(e.getMessage()));
            } catch (MethodNotAllowed e) {
                send(exchange, 405, error("Method not allowed"));
            } catch (IllegalArgumentException e) {
                send(exchange, 400, error("The request could not be read"));
            } catch (RuntimeException e) {
                e.printStackTrace();
                send(exchange, 500, error("Something went wrong on the server"));
            }
        }
    }

    private Map<String, Object> options() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("categories", manager.getBank().getCategories());
        List<String> levels = new ArrayList<>();
        for (Difficulty d : Difficulty.values()) {
            levels.add(d.getLabel());
        }
        body.put("difficulties", levels);
        body.put("counts", QuizManager.COUNT_CHOICES);
        body.put("secondsPerQuestion", manager.getSecondsPerQuestion());
        body.put("passPercentage", manager.getPassPercentage());
        body.put("bankSize", manager.getBank().size());
        return body;
    }

    private Map<String, Object> preview(Map<String, String> form) throws InvalidInputException {
        int requested = manager.validateCount(readInt(form, "count"));
        List<Question> pool = manager.findCandidates(
                form.getOrDefault("category", QuestionBank.ALL),
                form.getOrDefault("difficulty", QuestionBank.ALL));
        int count = Math.min(requested, pool.size());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("requested", requested);
        body.put("questionCount", count);
        body.put("durationSeconds", manager.getDurationMillis(count) / 1000);
        return body;
    }

    private Map<String, Object> start(Map<String, String> form) throws InvalidInputException {
        Quiz quiz = manager.startQuiz(
                form.getOrDefault("category", QuestionBank.ALL),
                form.getOrDefault("difficulty", QuestionBank.ALL),
                readInt(form, "count"));
        return describe(quiz);
    }

    private Map<String, Object> answer(Map<String, String> form) throws QuizException {
        Quiz quiz = manager.getQuiz(form.get("quizId"));
        quiz.answer(readInt(form, "question"), readInt(form, "option"));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("answers", quiz.getAnswers());
        body.put("remainingMillis", quiz.getRemainingMillis());
        return body;
    }

    /**
     * Current state of a quiz. Correct answers are included only after
     * submission, so they cannot be read from the browser during the quiz.
     */
    private Map<String, Object> describe(Quiz quiz) {
        Result result = quiz.getResult();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("quizId", quiz.getId());
        body.put("submitted", result != null);
        body.put("remainingMillis", quiz.getRemainingMillis());
        body.put("durationMillis", quiz.getDurationMillis());
        if (result == null) {
            List<Object> questions = new ArrayList<>();
            for (Question q : quiz.getQuestions()) {
                questions.add(describeQuestion(q));
            }
            body.put("questions", questions);
            body.put("answers", quiz.getAnswers());
        } else {
            body.put("result", describeResult(result));
        }
        return body;
    }

    private Map<String, Object> describeQuestion(Question q) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("category", q.getCategory());
        item.put("difficulty", q.getDifficulty().getLabel());
        item.put("type", q.getTypeLabel());
        item.put("marks", q.getMarks());
        item.put("text", q.getText());
        item.put("options", q.getOptions());
        return item;
    }

    private Map<String, Object> describeResult(Result r) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("totalQuestions", r.getTotalQuestions());
        body.put("correct", r.getCorrect());
        body.put("incorrect", r.getIncorrect());
        body.put("unanswered", r.getUnanswered());
        body.put("marksObtained", r.getMarksObtained());
        body.put("totalMarks", r.getTotalMarks());
        body.put("percentage", r.getPercentage());
        body.put("passPercentage", r.getPassPercentage());
        body.put("passed", r.isPassed());
        body.put("autoSubmitted", r.isAutoSubmitted());
        body.put("timeTakenMillis", r.getTimeTakenMillis());
        List<Object> reviews = new ArrayList<>();
        for (QuestionReview review : r.getReviews()) {
            Map<String, Object> item = describeQuestion(review.getQuestion());
            item.put("selected", review.getSelectedIndex());
            item.put("correctIndex", review.getQuestion().getCorrectIndex());
            item.put("status", review.getStatus().name());
            item.put("explanation", review.getQuestion().getExplanation());
            reviews.add(item);
        }
        body.put("reviews", reviews);
        return body;
    }

    private static int readInt(Map<String, String> form, String name) throws InvalidInputException {
        String value = form.get(name);
        if (value == null) {
            throw new InvalidInputException("Missing value: " + name);
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new InvalidInputException("Value of " + name + " must be a whole number");
        }
    }

    private static Map<String, String> readForm(HttpExchange exchange)
            throws IOException, InvalidInputException {
        try (InputStream in = exchange.getRequestBody()) {
            byte[] data = in.readNBytes(MAX_BODY_BYTES + 1);
            if (data.length > MAX_BODY_BYTES) {
                throw new InvalidInputException("The request is too large");
            }
            return parseForm(new String(data, StandardCharsets.UTF_8));
        }
    }

    private static Map<String, String> parseForm(String encoded) {
        Map<String, String> values = new HashMap<>();
        if (encoded == null || encoded.isEmpty()) {
            return values;
        }
        for (String pair : encoded.split("&")) {
            int equals = pair.indexOf('=');
            if (equals > 0) {
                values.put(URLDecoder.decode(pair.substring(0, equals), StandardCharsets.UTF_8),
                        URLDecoder.decode(pair.substring(equals + 1), StandardCharsets.UTF_8));
            }
        }
        return values;
    }

    private static void requireMethod(String actual, String expected) {
        if (!actual.equals(expected)) {
            throw new MethodNotAllowed();
        }
    }

    private static Map<String, Object> error(String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", message);
        return body;
    }

    private static void send(HttpExchange exchange, int status, Object body) throws IOException {
        byte[] data = JsonUtil.toJson(body).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, data.length);
        exchange.getResponseBody().write(data);
    }

    private static final class MethodNotAllowed extends RuntimeException {
        private static final long serialVersionUID = 1L;
    }
}
