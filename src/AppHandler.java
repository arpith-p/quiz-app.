import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;

/**
 * Every page and form of the application. Who may use what is decided in ONE place, in handle():
 * each route is registered with the access it needs, and the check runs on the server before any
 * page code runs. The role comes from the server-side session, never from anything the browser sends,
 * so a student who types a teacher address or posts a teacher form directly is refused with 403.
 */
public class AppHandler implements HttpHandler {

    /** Who may call a route. */
    private enum Access { PUBLIC, ANY_USER, STUDENT, TEACHER }

    private interface Action {
        Response handle(Request request) throws Exception;
    }

    private record Route(Access access, Action action) {
    }

    private static final int MAX_BODY_BYTES = 16 * 1024;

    private final QuizManager quizzes;
    private final QuestionBank bank;
    private final UserStore users;
    private final AttemptStore attempts;
    private final SessionManager sessions;
    private final boolean allowRegistration;
    private final Set<String> allowedHosts;
    private final Map<String, Route> routes = new HashMap<>();
    private final Set<String> knownPaths = new java.util.HashSet<>();

    public AppHandler(QuizManager quizzes, UserStore users, AttemptStore attempts,
                      SessionManager sessions, int port, boolean allowRegistration) {
        this.quizzes = quizzes;
        this.bank = quizzes.getBank();
        this.users = users;
        this.attempts = attempts;
        this.sessions = sessions;
        this.allowRegistration = allowRegistration;
        // Only these Host values are served. This blocks "DNS rebinding", where a web page
        // from another site tries to talk to the application running on this computer.
        this.allowedHosts = Set.of("localhost:" + port, "127.0.0.1:" + port, "[::1]:" + port);

        // ----- anyone -----
        add("GET", "/", Access.PUBLIC, this::root);
        add("GET", "/login", Access.PUBLIC, this::loginPage);
        add("POST", "/login", Access.PUBLIC, this::login);
        add("GET", "/register", Access.PUBLIC, this::registerPage);
        add("POST", "/register", Access.PUBLIC, this::register);
        // ----- any signed-in user -----
        add("POST", "/logout", Access.ANY_USER, this::logout);
        add("GET", "/account", Access.ANY_USER, r -> Response.html(200, Pages.account(viewer(r), null, flash(r))));
        add("POST", "/account/password", Access.ANY_USER, this::changePassword);
        // ----- students only -----
        add("GET", "/student", Access.STUDENT, this::studentHome);
        add("GET", "/student/setup", Access.STUDENT, this::setupPage);
        add("POST", "/student/quiz/start", Access.STUDENT, this::startQuiz);
        add("GET", "/student/quiz", Access.STUDENT, this::quizPage);
        add("POST", "/student/quiz/answer", Access.STUDENT, this::saveAnswer);
        add("GET", "/student/quiz/confirm", Access.STUDENT, this::confirmPage);
        add("POST", "/student/quiz/submit", Access.STUDENT, this::submitQuiz);
        add("GET", "/student/quiz/result", Access.STUDENT, this::quizFinished);
        add("GET", "/student/results", Access.STUDENT, this::studentResults);
        add("GET", "/student/results/view", Access.STUDENT, this::studentResultView);
        // ----- teachers only -----
        add("GET", "/teacher", Access.TEACHER, this::teacherHome);
        add("GET", "/teacher/questions", Access.TEACHER, r -> questionsPage(r, "", Map.of(), null));
        add("POST", "/teacher/questions/mcq", Access.TEACHER, this::createMultipleChoice);
        add("POST", "/teacher/questions/tf", Access.TEACHER, this::createTrueFalse);
        add("GET", "/teacher/results", Access.TEACHER, this::teacherResults);
        add("GET", "/teacher/results/view", Access.TEACHER, this::teacherResultView);
    }

    private void add(String method, String path, Access access, Action action) {
        routes.put(method + " " + path, new Route(access, action));
        knownPaths.add(path);
    }

    // =====================================================================
    // The gate: every request passes through here
    // =====================================================================

    @Override
    public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            Response response;
            try {
                response = dispatch(exchange);
            } catch (QuizException e) {
                response = Response.html(e.getStatusCode(), Pages.errorPage(null, e.getStatusCode(), e.getMessage()));
            } catch (IllegalArgumentException e) {
                response = Response.html(400, Pages.errorPage(null, 400, "The request could not be read."));
            } catch (Exception e) {
                e.printStackTrace();
                response = Response.html(500, Pages.errorPage(null, 500, "Something went wrong on the server."));
            }
            send(exchange, response);
        }
    }

    private Response dispatch(HttpExchange exchange) throws Exception {
        String method = exchange.getRequestMethod();
        String path = exchange.getRequestURI().getPath();

        String host = exchange.getRequestHeaders().getFirst("Host");
        if (host == null || !allowedHosts.contains(host.toLowerCase(Locale.ROOT))) {
            return Response.html(400, Pages.errorPage(null, 400,
                    "Open this application at http://localhost:" + portOf(exchange)));
        }

        Route route = routes.get(method + " " + path);
        if (route == null) {
            int status = knownPaths.contains(path) ? 405 : 404;
            return Response.html(status, Pages.errorPage(null, status,
                    status == 405 ? "That page cannot be used this way." : "There is no such page."));
        }

        SessionManager.Session session = sessions.find(cookie(exchange, SessionManager.COOKIE_NAME));
        Pages.Viewer viewer = session == null ? null : viewerFor(session);

        // 1. Must be signed in?
        if (route.access() != Access.PUBLIC && session == null) {
            return method.equals("GET") ? Response.redirect("/login?m=signin")
                    : Response.html(401, Pages.errorPage(null, 401, "Please sign in first."));
        }
        // 2. Must have the right role? The role is read from the server-side session only.
        if (session != null && ((route.access() == Access.STUDENT && session.getRole() != Role.STUDENT)
                || (route.access() == Access.TEACHER && session.getRole() != Role.TEACHER))) {
            String who = route.access() == Access.TEACHER ? "teachers" : "students";
            return Response.html(403, Pages.errorPage(viewer, 403, "This part of the application is only for " + who + "."));
        }

        // 3. Forms: must come from this application's own pages.
        Map<String, String> form = Map.of();
        if (method.equals("POST")) {
            String origin = exchange.getRequestHeaders().getFirst("Origin");
            if (origin != null && !allowedHosts.contains(origin.toLowerCase(Locale.ROOT).replaceFirst("^http://", ""))) {
                return Response.html(403, Pages.errorPage(viewer, 403, "The request came from another web site."));
            }
            form = readForm(exchange);
            if (session != null && !sameSecret(session.getCsrfToken(), form.get("csrf"))) {
                return Response.html(403, Pages.errorPage(viewer, 403,
                        "The form has expired. Go back, reload the page and try again."));
            }
        }

        Request request = new Request(method, path, parseForm(exchange.getRequestURI().getRawQuery()), form, session);
        try {
            return route.action().handle(request);
        } catch (QuizException e) {
            return Response.html(e.getStatusCode(), Pages.errorPage(viewer, e.getStatusCode(), e.getMessage()));
        }
    }

    private Pages.Viewer viewer(Request request) {
        return viewerFor(request.getSession());
    }

    private Pages.Viewer viewerFor(SessionManager.Session session) {
        User user = users.find(session.getUserId());
        if (user == null) {
            user = new User(session.getUserId(), session.getUserId(), session.getRole(), "");
        }
        return new Pages.Viewer(user, session.getCsrfToken(), session.isDemoPassword());
    }

    // =====================================================================
    // Sign in, sign out, accounts
    // =====================================================================

    private Response root(Request r) {
        return Response.redirect(r.getSession() == null ? "/login" : r.getSession().getRole().getHomePath());
    }

    private Response loginPage(Request r) {
        if (r.getSession() != null) {
            return Response.redirect(r.getSession().getRole().getHomePath());
        }
        String message = switch (r.query("m")) {
            case "registered" -> "Account created. You can sign in now.";
            case "loggedout" -> "You have been signed out.";
            case "signin" -> "Please sign in to continue.";
            default -> null;
        };
        return Response.html(200, Pages.login("student", null, message, allowRegistration));
    }

    private Response login(Request r) {
        String id = r.form("username").trim();
        String password = r.form("password");
        Role role = Role.fromParameter(r.form("role"));
        String roleName = role == Role.TEACHER ? "teacher" : "student";

        long wait = sessions.lockSecondsLeft(id);
        if (wait > 0) {
            return Response.html(429, Pages.login(roleName, "Too many wrong attempts for this ID. Try again in "
                    + wait + " seconds.", null, allowRegistration));
        }
        User user = role == null ? null : users.authenticate(id, password, role);
        if (user == null) {
            sessions.recordFailure(id);
            // One message for every cause, so it does not reveal which IDs exist.
            return Response.html(401, Pages.login(roleName,
                    "Wrong ID, password or role. Check all three and try again.", null, allowRegistration));
        }
        sessions.clearFailures(id);
        boolean demo = password.equals(UserStore.DEMO_TEACHER_PASSWORD) || password.equals(UserStore.DEMO_STUDENT_PASSWORD);
        SessionManager.Session session = sessions.create(user, demo);
        return Response.redirect(user.role().getHomePath()).header("Set-Cookie", sessionCookie(session.getToken(), -1));
    }

    private static String sessionCookie(String token, int maxAgeSeconds) {
        return SessionManager.COOKIE_NAME + "=" + token + "; Path=/; HttpOnly; SameSite=Strict"
                + (maxAgeSeconds >= 0 ? "; Max-Age=" + maxAgeSeconds : "");
    }

    private Response logout(Request r) {
        sessions.remove(r.getSession().getToken());
        return Response.redirect("/login?m=loggedout").header("Set-Cookie", sessionCookie("", 0));
    }

    private Response registerPage(Request r) {
        if (!allowRegistration) {
            return Response.html(403, Pages.errorPage(null, 403, "Creating accounts is switched off. Ask your teacher."));
        }
        return Response.html(200, Pages.register(null, Map.of()));
    }

    private Response register(Request r) throws IOException {
        if (!allowRegistration) {
            return Response.html(403, Pages.errorPage(null, 403, "Creating accounts is switched off. Ask your teacher."));
        }
        try {
            if (!r.form("password").equals(r.form("confirm"))) {
                throw new InvalidInputException("The two passwords are not the same");
            }
            // Always a STUDENT account. There is no way to ask for another role here.
            users.registerStudent(r.form("username"), r.form("name"), r.form("password"));
        } catch (InvalidInputException e) {
            return Response.html(400, Pages.register(e.getMessage(),
                    Map.of("username", r.form("username"), "name", r.form("name"))));
        }
        return Response.redirect("/login?m=registered");
    }

    private Response changePassword(Request r) throws IOException {
        SessionManager.Session session = r.getSession();
        Pages.Viewer viewer = viewer(r);
        try {
            if (users.authenticate(session.getUserId(), r.form("current"), session.getRole()) == null) {
                throw new InvalidInputException("The current password is not correct");
            }
            if (!r.form("password").equals(r.form("confirm"))) {
                throw new InvalidInputException("The two new passwords are not the same");
            }
            users.changePassword(session.getUserId(), r.form("password"));
        } catch (InvalidInputException e) {
            return Response.html(400, Pages.account(viewer, e.getMessage(), null));
        }
        session.clearDemoPassword();
        sessions.removeOthers(session.getUserId(), session.getToken());
        return Response.redirect("/account?m=password");
    }

    private static String flash(Request r) {
        return r.query("m").equals("password") ? "Password changed. Other devices were signed out." : null;
    }

    // =====================================================================
    // Student pages
    // =====================================================================

    private Response studentHome(Request r) {
        return Response.html(200, Pages.studentHome(viewer(r), quizzes.findActiveQuiz(r.userId()),
                attempts.forStudent(r.userId())));
    }

    private Response setupPage(Request r) {
        return setupPage(r, r.query("category"), r.query("difficulty"), r.queryInt("count", 10), null);
    }

    private Response setupPage(Request r, String category, String difficulty, int count, String error) {
        if (category.isEmpty()) {
            category = QuestionBank.ALL;
        }
        if (difficulty.isEmpty()) {
            difficulty = QuestionBank.ALL;
        }
        List<String> levels = new ArrayList<>();
        for (Difficulty d : Difficulty.values()) {
            levels.add(d.getLabel());
        }
        int available = 0;
        long seconds = 0;
        try {
            quizzes.validateCount(count);
            available = Math.min(count, quizzes.findCandidates(category, difficulty).size());
            seconds = quizzes.getDurationMillis(available) / 1000;
        } catch (InvalidInputException e) {
            // An unusable selection falls back to the defaults, so the page can still be shown.
            if (error == null) {
                error = e.getMessage();
            }
            category = QuestionBank.ALL;
            difficulty = QuestionBank.ALL;
            count = 10;
            available = Math.min(count, bank.size());
            seconds = quizzes.getDurationMillis(available) / 1000;
        }
        return Response.html(error == null ? 200 : 400, Pages.setup(viewer(r), new Pages.Setup(bank.getCategories(), levels,
                QuizManager.COUNT_CHOICES, category, difficulty, count, available, seconds,
                quizzes.getPassPercentage(), quizzes.getSecondsPerQuestion(), error)));
    }

    private Response startQuiz(Request r) throws QuizException {
        Quiz running = quizzes.findActiveQuiz(r.userId());
        if (running != null) {
            return Response.redirect(quizUrl(running, 0));
        }
        String category = r.form("category").isEmpty() ? QuestionBank.ALL : r.form("category");
        String difficulty = r.form("difficulty").isEmpty() ? QuestionBank.ALL : r.form("difficulty");
        try {
            Quiz quiz = quizzes.startQuiz(r.userId(), category, difficulty, r.formInt("count"));
            return Response.redirect(quizUrl(quiz, 0));
        } catch (InvalidInputException e) {
            return setupPage(r, category, difficulty, 10, e.getMessage());
        }
    }

    private static String quizUrl(Quiz quiz, int index) {
        return "/student/quiz?id=" + quiz.getId() + "&q=" + index;
    }

    private Response quizPage(Request r) throws QuizException {
        Quiz quiz = quizzes.getQuiz(r.query("id"), r.userId());
        if (quiz.isSubmitted()) {
            return Response.redirect("/student/results/view?id=" + quiz.getId());
        }
        int index = Math.max(0, Math.min(quiz.getQuestions().size() - 1, r.queryInt("q", 0)));
        return Response.html(200, Pages.quiz(viewer(r), quiz, index, null));
    }

    private Response saveAnswer(Request r) throws QuizException {
        Quiz quiz = quizzes.getQuiz(r.form("id"), r.userId());
        int index = r.formInt("q");
        try {
            quiz.answer(index, r.formInt("option"));
        } catch (QuizClosedException e) {
            return Response.redirect("/student/quiz/result?id=" + quiz.getId());
        }
        return Response.redirect(quizUrl(quiz, index));
    }

    private Response confirmPage(Request r) throws QuizException {
        Quiz quiz = quizzes.getQuiz(r.query("id"), r.userId());
        if (quiz.isSubmitted()) {
            return Response.redirect("/student/results/view?id=" + quiz.getId());
        }
        int index = Math.max(0, Math.min(quiz.getQuestions().size() - 1, r.queryInt("q", 0)));
        return Response.html(200, Pages.confirm(viewer(r), quiz, index));
    }

    private Response submitQuiz(Request r) throws QuizException {
        Quiz quiz = quizzes.getQuiz(r.form("id"), r.userId());
        quiz.submit();
        return Response.redirect("/student/results/view?id=" + quiz.getId());
    }

    /** Where the browser lands when time runs out: submits the quiz if needed, then shows the result. */
    private Response quizFinished(Request r) throws QuizException {
        Quiz quiz = quizzes.getQuiz(r.query("id"), r.userId());
        return Response.redirect(quiz.isSubmitted() ? "/student/results/view?id=" + quiz.getId() : quizUrl(quiz, 0));
    }

    private Response studentResults(Request r) {
        return Response.html(200, Pages.studentResults(viewer(r), attempts.forStudent(r.userId())));
    }

    private Response studentResultView(Request r) throws QuizNotFoundException {
        Attempt attempt = attempts.find(r.query("id"));
        // A result of another student is reported as "not found", exactly like one that does not exist.
        if (attempt == null || !attempt.getStudentId().equalsIgnoreCase(r.userId())) {
            throw new QuizNotFoundException("Result not found.");
        }
        return Response.html(200, Pages.result(viewer(r), attempt, users.find(r.userId()), false));
    }

    // =====================================================================
    // Teacher pages
    // =====================================================================

    private Response teacherHome(Request r) {
        return Response.html(200, Pages.teacherHome(viewer(r), bank.size(), bank.teacherCreatedCount(),
                users.students().size(), attempts.size(), quizzes.activeQuizzes().size()));
    }

    private Response questionsPage(Request r, String formName, Map<String, String> values, String error) {
        String message = r.query("added").equals("1") ? "Question saved. Students can get it in new quizzes now." : null;
        return Response.html(error == null ? 200 : 400,
                Pages.teacherQuestions(viewer(r), bank, formName, values, error, message));
    }

    private Response createMultipleChoice(Request r) throws IOException {
        try {
            List<String> options = new ArrayList<>();
            for (char letter : "ABCD".toCharArray()) {
                options.add(clean(r.form("opt" + letter), 120, "Option " + letter));
            }
            if (options.stream().map(o -> o.toLowerCase(Locale.ROOT)).distinct().count() < options.size()) {
                throw new InvalidInputException("The four options must be different from each other");
            }
            int answer = "ABCD".indexOf(r.form("answer"));
            if (r.form("answer").length() != 1 || answer < 0) {
                throw new InvalidInputException("Choose the correct answer: A, B, C or D");
            }
            bank.addTeacherQuestion(new MultipleChoiceQuestion(
                    clean(r.form("category"), 40, "Category"), difficulty(r.form("difficulty")),
                    clean(r.form("text"), 300, "Question"), options, answer,
                    clean(r.form("explanation"), 300, "Explanation")));
        } catch (InvalidInputException | IllegalArgumentException e) {
            return questionsPage(r, "mcq", r.formCopy(), e.getMessage());
        }
        return Response.redirect("/teacher/questions?added=1");
    }

    private Response createTrueFalse(Request r) throws IOException {
        try {
            String answer = r.form("answer");
            if (!answer.equals("True") && !answer.equals("False")) {
                throw new InvalidInputException("Choose the correct answer: True or False");
            }
            bank.addTeacherQuestion(new TrueFalseQuestion(
                    clean(r.form("category"), 40, "Category"), difficulty(r.form("difficulty")),
                    clean(r.form("text"), 300, "Statement"), answer.equals("True"),
                    clean(r.form("explanation"), 300, "Explanation")));
        } catch (InvalidInputException | IllegalArgumentException e) {
            return questionsPage(r, "tf", r.formCopy(), e.getMessage());
        }
        return Response.redirect("/teacher/questions?added=1");
    }

    /** Accepts "Easy (1 mark)" as well as "Easy". */
    private static Difficulty difficulty(String text) throws InvalidInputException {
        String word = text.trim().split(" ")[0];
        for (Difficulty d : Difficulty.values()) {
            if (d.getLabel().equalsIgnoreCase(word)) {
                return d;
            }
        }
        throw new InvalidInputException("Choose a difficulty: Easy, Medium or Hard");
    }

    /** Trims, joins lines into one, and checks the length. */
    private static String clean(String text, int maxLength, String field) throws InvalidInputException {
        String value = text == null ? "" : text.trim().replaceAll("\\s+", " ");
        if (value.isEmpty()) {
            throw new InvalidInputException(field + " cannot be empty");
        }
        if (value.length() > maxLength) {
            throw new InvalidInputException(field + " can have at most " + maxLength + " characters");
        }
        if (value.chars().anyMatch(Character::isISOControl)) {
            throw new InvalidInputException(field + " contains characters that are not allowed");
        }
        return value;
    }

    private Map<String, User> accountsById() {
        Map<String, User> byId = new LinkedHashMap<>();
        for (User s : users.students()) {
            byId.put(s.id().toLowerCase(Locale.ROOT), s);
        }
        return byId;
    }

    private Response teacherResults(Request r) {
        String selected = r.query("student").trim();
        List<Attempt> shown = new ArrayList<>();
        for (Attempt a : attempts.all()) {
            if (selected.isEmpty() || a.getStudentId().equalsIgnoreCase(selected)) {
                shown.add(a);
            }
        }
        List<Quiz> running = new ArrayList<>();
        for (Quiz q : quizzes.activeQuizzes()) {
            if (selected.isEmpty() || q.getOwnerId().equalsIgnoreCase(selected)) {
                running.add(q);
            }
        }
        return Response.html(200, Pages.teacherResults(viewer(r), users.students(), selected, shown, running,
                accountsById()));
    }

    private Response teacherResultView(Request r) throws QuizNotFoundException {
        Attempt attempt = attempts.find(r.query("id"));
        if (attempt == null) {
            throw new QuizNotFoundException("Result not found.");
        }
        return Response.html(200, Pages.result(viewer(r), attempt, users.find(attempt.getStudentId()), true));
    }

    // =====================================================================
    // HTTP details
    // =====================================================================

    private static int portOf(HttpExchange exchange) {
        return exchange.getLocalAddress().getPort();
    }

    private static boolean sameSecret(String expected, String given) {
        return given != null && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                given.getBytes(StandardCharsets.UTF_8));
    }

    private static String cookie(HttpExchange exchange, String name) {
        List<String> headers = exchange.getRequestHeaders().get("Cookie");
        if (headers == null) {
            return null;
        }
        for (String header : headers) {
            for (String part : header.split(";")) {
                String[] pair = part.trim().split("=", 2);
                if (pair.length == 2 && pair[0].equals(name)) {
                    return pair[1];
                }
            }
        }
        return null;
    }

    private static Map<String, String> readForm(HttpExchange exchange) throws IOException, InvalidInputException {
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

    private static void send(HttpExchange exchange, Response response) throws IOException {
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", response.getContentType());
        headers.set("Cache-Control", "no-store");
        headers.set("X-Content-Type-Options", "nosniff");
        headers.set("X-Frame-Options", "DENY");
        // same-origin (not no-referrer): browsers send "Origin: null" on forms under no-referrer, which the Origin check must refuse.
        headers.set("Referrer-Policy", "same-origin");
        // No scripts are allowed at all, which also blocks injected script. Styles may be inline
        // because the countdown is a small generated stylesheet.
        headers.set("Content-Security-Policy", "default-src 'none'; style-src 'self' 'unsafe-inline'; "
                + "form-action 'self'; frame-ancestors 'none'; base-uri 'none'");
        for (String[] header : response.getHeaders()) {
            headers.add(header[0], header[1]);
        }
        byte[] body = response.getBody();
        boolean empty = body.length == 0 || exchange.getRequestMethod().equals("HEAD");
        exchange.sendResponseHeaders(response.getStatus(), empty ? -1 : body.length);
        if (!empty) {
            exchange.getResponseBody().write(body);
        }
    }
}
