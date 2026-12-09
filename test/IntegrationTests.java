import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tests the running web application through real HTTP requests, the way a browser or a student
 * typing addresses by hand would use it. The most important checks are the ones that call
 * teacher addresses with a student's session: the Java server must refuse them.
 * Run with test/run-integration (see README).
 */
public class IntegrationTests {

    private interface Body {
        void run() throws Exception;
    }

    private record Reply(int status, Map<String, List<String>> headers, String body) {
        String header(String name) {
            List<String> values = headers.get(name.toLowerCase());
            return values == null ? null : values.get(0);
        }
    }

    /** A very small browser: keeps one session cookie and never follows redirects by itself. */
    private static final class Browser {
        private final HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
        private final String base;
        private String cookie;
        private String token;

        Browser(String base) {
            this.base = base;
        }

        Reply get(String path) throws Exception {
            return send(HttpRequest.newBuilder(URI.create(base + path)).GET());
        }

        /** Posts a form together with the form secret of this session, as a real page would. */
        Reply post(String path, String... pairs) throws Exception {
            Map<String, String> form = new LinkedHashMap<>();
            form.put("csrf", token());
            put(form, pairs);
            return postRaw(path, form, Map.of());
        }

        Reply postWithoutToken(String path, String... pairs) throws Exception {
            Map<String, String> form = new LinkedHashMap<>();
            put(form, pairs);
            return postRaw(path, form, Map.of());
        }

        Reply postRaw(String path, Map<String, String> form, Map<String, String> headers) throws Exception {
            StringBuilder body = new StringBuilder();
            for (Map.Entry<String, String> e : form.entrySet()) {
                if (body.length() > 0) {
                    body.append('&');
                }
                body.append(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8)).append('=')
                        .append(URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8));
            }
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base + path))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
            headers.forEach(request::header);
            return send(request);
        }

        private static void put(Map<String, String> form, String[] pairs) {
            for (int i = 0; i < pairs.length; i += 2) {
                form.put(pairs[i], pairs[i + 1]);
            }
        }

        private Reply send(HttpRequest.Builder request) throws Exception {
            if (cookie != null) {
                request.header("Cookie", cookie);
            }
            HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            String set = response.headers().firstValue("Set-Cookie").orElse(null);
            if (set != null) {
                String pair = set.substring(0, set.indexOf(';'));
                cookie = pair.endsWith("=") ? null : pair;
            }
            Reply reply = new Reply(response.statusCode(), response.headers().map(), response.body());
            ALL_PAGES.add(reply.body());
            return reply;
        }

        /** The form secret of the current session, read from the hidden field of any page. */
        String token() throws Exception {
            if (token == null) {
                Matcher m = Pattern.compile("name=\"csrf\" value=\"([^\"]+)\"").matcher(get("/account").body());
                if (!m.find()) {
                    throw new AssertionError("no form secret on the page (signed in?)");
                }
                token = m.group(1);
            }
            return token;
        }

        Reply login(String role, String id, String password) throws Exception {
            Reply reply = postRaw("/login", orderedForm("role", role, "username", id, "password", password), Map.of());
            token = null;
            return reply;
        }

        String cookie() {
            return cookie;
        }
    }

    private static final List<String> ALL_PAGES = new ArrayList<>();
    private static int passed;
    private static int failed;

    private static Path dataDir;
    private static QuestionBank bank;
    private static QuizManager manager;
    private static AttemptStore attempts;
    private static WebServer server;
    private static String base;

    public static void main(String[] args) throws Exception {
        dataDir = Files.createTempDirectory("quizapp-it");
        start();

        Browser anonymous = new Browser(base);
        Browser teacher = new Browser(base);
        Browser student1 = new Browser(base);
        Browser student2 = new Browser(base);

        // ------------------------------------------------------------------ sign in
        test("Anonymous visitors are sent to the login page for every protected address", () -> {
            for (String path : List.of("/student", "/student/setup", "/student/results", "/teacher",
                    "/teacher/questions", "/teacher/results", "/account")) {
                Reply r = anonymous.get(path);
                equal(303, r.status());
                check(r.header("Location").startsWith("/login"), path + " -> " + r.header("Location"));
            }
            equal(200, anonymous.get("/login").status());
            check(anonymous.get("/login").body().contains("Teacher"), "role choice missing");
        });
        test("Anonymous POST to a teacher or student address is refused with 401", () -> {
            int before = bank.size();
            equal(401, anonymous.postWithoutToken("/teacher/questions/mcq", "category", "X", "text", "Q?").status());
            equal(401, anonymous.postWithoutToken("/teacher/questions/tf", "category", "X").status());
            equal(401, anonymous.postWithoutToken("/student/quiz/start", "count", "5").status());
            equal(before, bank.size());
        });
        test("Wrong password, unknown ID and wrong role all fail with the same message", () -> {
            Reply wrong = anonymous.login("student", "student1", "nope-nope");
            Reply unknown = anonymous.login("student", "ghost", "student123");
            Reply wrongRole = anonymous.login("teacher", "student1", "student123");
            Reply wrongRole2 = anonymous.login("student", "teacher", "teacher123");
            for (Reply r : List.of(wrong, unknown, wrongRole, wrongRole2)) {
                equal(401, r.status());
                check(r.header("Set-Cookie") == null, "cookie given");
            }
            String message = "Wrong ID, password or role. Check all three and try again.";
            for (Reply r : List.of(wrong, unknown, wrongRole, wrongRole2)) {
                check(r.body().contains(message), "different message");
            }
            equal(401, anonymous.login("admin", "teacher", "teacher123").status());
        });
        test("Student and teacher can sign in; the cookie is HttpOnly and SameSite=Strict", () -> {
            Reply s = student1.login("student", "student1", "student123");
            equal(303, s.status());
            equal("/student", s.header("Location"));
            String cookie = s.header("Set-Cookie");
            check(cookie.contains("HttpOnly") && cookie.contains("SameSite=Strict"), cookie);
            Reply t = teacher.login("teacher", "teacher", "teacher123");
            equal("/teacher", t.header("Location"));
            equal(303, student2.login("student", "student2", "student123").status());
        });

        // ------------------------------------------------------------------ student blocked from teacher actions
        test("A student gets 403 on every teacher page", () -> {
            for (String path : List.of("/teacher", "/teacher/questions", "/teacher/results",
                    "/teacher/results/view?id=anything", "/teacher/results?student=student2")) {
                equal(403, student1.get(path).status());
            }
        });
        test("A student cannot create questions by posting the teacher forms directly", () -> {
            int before = bank.size();
            Reply mcq = student1.post("/teacher/questions/mcq", "category", "Hacked", "difficulty", "Easy",
                    "text", "Injected question?", "optA", "a", "optB", "b", "optC", "c", "optD", "d",
                    "answer", "A", "explanation", "because");
            Reply tf = student1.post("/teacher/questions/tf", "category", "Hacked", "difficulty", "Easy",
                    "text", "Injected statement.", "answer", "True", "explanation", "because");
            equal(403, mcq.status());
            equal(403, tf.status());
            equal(before, bank.size());
            check(!bank.getCategories().contains("Hacked"), "question was created");
            check(!Files.exists(dataDir.resolve("teacher-questions.txt")), "file written by a student");
        });
        test("Adding role=teacher or similar parameters does not raise a student's rights", () -> {
            equal(403, student1.get("/teacher?role=teacher").status());
            equal(403, student1.get("/teacher/results?role=TEACHER&admin=true").status());
            equal(403, student1.post("/teacher/questions/tf", "role", "teacher", "category", "Hacked").status());
            equal(401, anonymous.login("student", "student1", "wrong").status());
            equal(303, new Browser(base).get("/teacher").status());
        });
        test("A forged or guessed session cookie is not accepted", () -> {
            Browser forger = new Browser(base);
            for (String fake : List.of("QUIZSESSION=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "QUIZSESSION=teacher",
                    "QUIZSESSION=", "role=teacher")) {
                HttpResponse<String> r = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
                        .send(HttpRequest.newBuilder(URI.create(base + "/teacher/results")).header("Cookie", fake).build(),
                                HttpResponse.BodyHandlers.ofString());
                equal(303, r.statusCode());
            }
            equal(303, forger.get("/teacher/results").status());
        });
        test("A teacher form without the form secret is refused, even for a signed-in teacher", () -> {
            int before = bank.size();
            Reply r = teacher.postWithoutToken("/teacher/questions/tf", "category", "NoToken", "difficulty", "Easy",
                    "text", "Statement?", "answer", "True", "explanation", "x");
            equal(403, r.status());
            equal(before, bank.size());
            equal(403, teacher.postRaw("/teacher/questions/tf", orderedForm("csrf", "wrong", "category", "NoToken"), Map.of()).status());
        });
        test("A form from another web site (wrong Origin) is refused", () -> {
            int before = bank.size();
            Reply r = teacher.postRaw("/teacher/questions/tf", orderedForm("csrf", teacher.token(), "category", "Cross",
                    "difficulty", "Easy", "text", "Statement?", "answer", "True", "explanation", "x"),
                    Map.of("Origin", "http://evil.example"));
            equal(403, r.status());
            equal(before, bank.size());
        });
        test("A request with a foreign Host header is refused (DNS rebinding)", () -> {
            String reply = rawRequest("GET /login HTTP/1.1\r\nHost: evil.example\r\nConnection: close\r\n\r\n");
            check(reply.startsWith("HTTP/1.1 400"), reply.split("\r\n")[0]);
        });

        // ------------------------------------------------------------------ teacher blocked from student actions
        test("A teacher gets 403 on student pages and cannot take quizzes", () -> {
            equal(403, teacher.get("/student").status());
            equal(403, teacher.get("/student/setup").status());
            equal(403, teacher.post("/student/quiz/start", "category", "All", "difficulty", "All", "count", "5").status());
            equal(0, manager.activeQuizzes().size());
        });

        // ------------------------------------------------------------------ teacher creates questions
        test("Teacher creates a multiple choice and a true/false question", () -> {
            int before = bank.size();
            Reply mcq = teacher.post("/teacher/questions/mcq", "category", "Teacher Topic", "difficulty", "Hard",
                    "text", "Which operator means logical OR | in Java?", "optA", "&&", "optB", "||", "optC", "!",
                    "optD", "^", "answer", "B", "explanation", "|| is logical OR; | is bitwise <b>OR</b>.");
            equal(303, mcq.status());
            equal("/teacher/questions?added=1", mcq.header("Location"));
            Reply tf = teacher.post("/teacher/questions/tf", "category", "Teacher Topic", "difficulty", "Easy",
                    "text", "Java source files end in .java.", "answer", "True", "explanation", "That is the convention.");
            equal(303, tf.status());
            equal(before + 2, bank.size());
            Reply page = teacher.get("/teacher/questions?added=1");
            check(page.body().contains("Question saved"), "no confirmation");
            check(page.body().contains("Which operator means logical OR | in Java?"), "question not listed");
            check(page.body().contains("<td>Teacher</td>"), "source not shown");
            check(!page.body().contains("<b>OR</b>"), "explanation was not escaped");
        });
        test("Invalid teacher input is rejected with a message and saves nothing", () -> {
            int before = bank.size();
            Reply same = teacher.post("/teacher/questions/mcq", "category", "Bad", "difficulty", "Easy", "text", "Q one?",
                    "optA", "same", "optB", "Same", "optC", "c", "optD", "d", "answer", "A", "explanation", "e");
            equal(400, same.status());
            check(same.body().contains("must be different"), "message missing");
            check(same.body().contains("Q one?"), "form was not filled in again");
            equal(400, teacher.post("/teacher/questions/mcq", "category", "Bad", "difficulty", "Easy", "text", "Q two?",
                    "optA", "a", "optB", "b", "optC", "c", "optD", "d", "answer", "E", "explanation", "e").status());
            equal(400, teacher.post("/teacher/questions/mcq", "category", "Bad", "difficulty", "Easy", "text", "Q three?",
                    "optA", "a", "optB", "b", "optC", "c", "optD", "d", "answer", "A", "explanation", "  ").status());
            equal(400, teacher.post("/teacher/questions/tf", "category", "Bad", "difficulty", "Extreme", "text", "S?",
                    "answer", "True", "explanation", "e").status());
            equal(400, teacher.post("/teacher/questions/tf", "category", "Bad", "difficulty", "Easy", "text", "S?",
                    "answer", "Maybe", "explanation", "e").status());
            equal(400, teacher.post("/teacher/questions/tf", "category", "x".repeat(41), "difficulty", "Easy", "text", "S?",
                    "answer", "True", "explanation", "e").status());
            equal(400, teacher.post("/teacher/questions/tf", "category", "Teacher Topic", "difficulty", "Easy",
                    "text", "java source files end in .java.", "answer", "True", "explanation", "dup").status());
            equal(before, bank.size());
        });

        // ------------------------------------------------------------------ student takes a quiz
        String[] quizId = new String[1];
        test("Student starts a quiz on the teacher's category and sees questions without answers", () -> {
            Reply setup = student1.get("/student/setup?category=Teacher+Topic&difficulty=All&count=10");
            equal(200, setup.status());
            check(setup.body().contains("<option value=\"Teacher Topic\" selected>"), "new category missing");
            Reply start = student1.post("/student/quiz/start", "category", "Teacher Topic", "difficulty", "All", "count", "10");
            equal(303, start.status());
            Matcher m = Pattern.compile("id=([0-9a-f-]{36})&q=0").matcher(start.header("Location"));
            check(m.find(), start.header("Location"));
            quizId[0] = m.group(1);
            Reply page = student1.get(start.header("Location"));
            equal(200, page.status());
            check(page.body().contains("Question 1 of 2"), "wrong question count");
            check(page.body().contains("Time remaining"), "no timer");
            check(page.body().contains("http-equiv=\"refresh\""), "no auto-submit redirect");
            check(!page.body().contains("That is the convention.") && !page.body().contains("logical OR; | is bitwise"),
                    "explanation visible during the quiz");
            check(page.body().contains("Less than 10 seconds left"), "warning missing");
        });
        test("A second quiz cannot be started while one is running; the student is sent back to it", () -> {
            Reply again = student1.post("/student/quiz/start", "category", "All", "difficulty", "All", "count", "5");
            equal(303, again.status());
            check(again.header("Location").contains(quizId[0]), again.header("Location"));
            equal(1, manager.activeQuizzes().size());
        });
        test("Teacher sees the running quiz as In progress", () -> {
            Reply r = teacher.get("/teacher/results");
            check(r.body().contains("In progress"), "status missing");
            check(r.body().contains("student1"), "student missing");
        });
        test("Another student cannot open, answer or submit someone else's quiz", () -> {
            equal(404, student2.get("/student/quiz?id=" + quizId[0] + "&q=0").status());
            equal(404, student2.get("/student/quiz/confirm?id=" + quizId[0]).status());
            equal(404, student2.get("/student/quiz/result?id=" + quizId[0]).status());
            equal(404, student2.post("/student/quiz/answer", "id", quizId[0], "q", "0", "option", "0").status());
            equal(404, student2.post("/student/quiz/submit", "id", quizId[0]).status());
            Quiz quiz = manager.getQuiz(quizId[0], "student1");
            equal(0, quiz.getAnsweredCount());
            check(!quiz.isSubmitted(), "quiz was submitted by someone else");
        });
        test("Student answers, changes an answer, clears one, and submits", () -> {
            Quiz quiz = manager.getQuiz(quizId[0], "student1");
            int correct0 = quiz.getQuestions().get(0).getCorrectIndex();
            equal(303, student1.post("/student/quiz/answer", "id", quizId[0], "q", "0", "option", String.valueOf(correct0)).status());
            equal(1, quiz.getAnsweredCount());
            int wrong1 = (quiz.getQuestions().get(1).getCorrectIndex() + 1) % quiz.getQuestions().get(1).getOptions().size();
            student1.post("/student/quiz/answer", "id", quizId[0], "q", "1", "option", String.valueOf(wrong1));
            equal(2, quiz.getAnsweredCount());
            student1.post("/student/quiz/answer", "id", quizId[0], "q", "1", "option", "-1");
            equal(1, quiz.getAnsweredCount());
            student1.post("/student/quiz/answer", "id", quizId[0], "q", "1", "option", String.valueOf(wrong1));
            equal(400, student1.post("/student/quiz/answer", "id", quizId[0], "q", "0", "option", "9").status());
            equal(400, student1.post("/student/quiz/answer", "id", quizId[0], "q", "7", "option", "0").status());

            Reply confirm = student1.get("/student/quiz/confirm?id=" + quizId[0] + "&q=1");
            check(confirm.body().contains("You have answered 2 of 2"), "confirm text");
            Reply submit = student1.post("/student/quiz/submit", "id", quizId[0]);
            equal(303, submit.status());
            equal("/student/results/view?id=" + quizId[0], submit.header("Location"));
            check(quiz.isSubmitted(), "not submitted");
            equal(400, student1.post("/student/quiz/answer", "id", quizId[0], "q", "0", "option", "0").status() == 303 ? 400 : 0);
        });
        test("The student sees their own result with correct answers and explanations", () -> {
            Reply r = student1.get("/student/results/view?id=" + quizId[0]);
            equal(200, r.status());
            check(r.body().contains("Quiz result"), "title");
            check(r.body().contains("Correct answer:"), "correct answers missing");
            check(r.body().contains("Your answer:"), "own answers missing");
            int marks = manager.getQuiz(quizId[0], "student1").getResult().getMarksObtained();
            check(r.body().contains("Final marks: " + marks + " out of"), "score");
            check(student1.get("/student/results").body().contains("/student/results/view?id=" + quizId[0]), "history");
        });
        test("Another student cannot see that result, in the list or by address", () -> {
            equal(404, student2.get("/student/results/view?id=" + quizId[0]).status());
            Reply list = student2.get("/student/results");
            check(!list.body().contains(quizId[0]), "other student's result listed");
            check(!list.body().contains("student1"), "other student's ID shown");
            equal(404, student2.get("/student/results/view?id=does-not-exist").status());
        });
        test("Teacher sees the finished attempt: student, answers, correct answers, score and status", () -> {
            Reply list = teacher.get("/teacher/results");
            check(list.body().contains("student1") && list.body().contains("Student One"), "student");
            check(list.body().contains("Submitted"), "status");
            check(list.body().contains("Teacher Topic"), "quiz");
            Reply detail = teacher.get("/teacher/results/view?id=" + quizId[0]);
            equal(200, detail.status());
            check(detail.body().contains("Student's answer:") && detail.body().contains("Correct answer:"), "answers");
            check(detail.body().contains("Student One (student1)"), "student name");
            check(detail.body().contains("Submitted"), "status on detail");
            int marks = manager.getQuiz(quizId[0], "student1").getResult().getMarksObtained();
            check(detail.body().contains("Final marks: " + marks + " out of"), "score on detail");
            check(teacher.get("/teacher/results?student=student2").body().contains("No finished attempts yet."), "filter");
            check(teacher.get("/teacher/results?student=student1").body().contains(quizId[0]), "filter student1");
            equal(404, teacher.get("/teacher/results/view?id=missing").status());
        });

        // ------------------------------------------------------------------ automatic submission
        test("An expired quiz is auto-submitted, its status is saved, and the timer stays server-side", () -> {
            equal(200, student2.get("/student/setup").status());
            Reply start = student2.post("/student/quiz/start", "category", "Teacher Topic", "difficulty", "Easy", "count", "5");
            equal(303, start.status());
            Matcher m = Pattern.compile("id=([0-9a-f-]{36})").matcher(start.header("Location"));
            check(m.find(), "no quiz id");
            String id = m.group(1);
            check(student2.get(start.header("Location")).body().contains("Question 1 of 1"), "one question expected");
            Thread.sleep(5800);   // 1 question x 5 seconds
            Reply result = student2.get("/student/quiz/result?id=" + id);
            equal("/student/results/view?id=" + id, result.header("Location"));
            Reply view = student2.get(result.header("Location"));
            check(view.body().contains("Time expired"), "banner");
            check(view.body().contains("Auto-submitted (time expired)"), "status");
            equal(400, student2.post("/student/quiz/answer", "id", id, "q", "0", "option", "0").status() == 303 ? 400 : 0);
            check(teacher.get("/teacher/results").body().contains("Auto-submitted (time expired)"), "teacher status");
        });

        // ------------------------------------------------------------------ registration, accounts, sessions
        test("Student self-registration only creates students and rejects bad or duplicate IDs", () -> {
            Browser fresh = new Browser(base);
            Reply r = fresh.postRaw("/register", orderedForm("username", "1MJ25AI005", "name", "<script>alert(1)</script>",
                    "password", "a-long-password", "confirm", "a-long-password", "role", "teacher"), Map.of());
            equal(303, r.status());
            equal(401, fresh.login("teacher", "1MJ25AI005", "a-long-password").status());
            equal(303, fresh.login("student", "1mj25ai005", "a-long-password").status());
            equal(403, fresh.get("/teacher").status());
            Reply taken = new Browser(base).postRaw("/register", orderedForm("username", "TEACHER", "name", "Fake",
                    "password", "a-long-password", "confirm", "a-long-password"), Map.of());
            equal(400, taken.status());
            equal(400, new Browser(base).postRaw("/register", orderedForm("username", "newone", "name", "N",
                    "password", "a-long-password", "confirm", "different-password"), Map.of()).status());
            equal(400, new Browser(base).postRaw("/register", orderedForm("username", "newone", "name", "N",
                    "password", "short", "confirm", "short"), Map.of()).status());
            Reply home = fresh.get("/student");
            check(home.body().contains("&lt;script&gt;alert(1)&lt;/script&gt;"), "name not escaped");
            check(!home.body().contains("<script>alert"), "script injected");
        });
        test("Changing the password signs out other browsers and rejects weak or published passwords", () -> {
            Browser a = new Browser(base);
            Browser b = new Browser(base);
            a.postRaw("/register", orderedForm("username", "pw.user", "name", "Pw", "password", "first-password",
                    "confirm", "first-password"), Map.of());
            a.login("student", "pw.user", "first-password");
            b.login("student", "pw.user", "first-password");
            equal(200, b.get("/student").status());
            equal(400, a.post("/account/password", "current", "wrong", "password", "second-password", "confirm", "second-password").status());
            equal(400, a.post("/account/password", "current", "first-password", "password", "student123", "confirm", "student123").status());
            equal(400, a.post("/account/password", "current", "first-password", "password", "second-password", "confirm", "other").status());
            equal(303, a.post("/account/password", "current", "first-password", "password", "second-password", "confirm", "second-password").status());
            equal(303, b.get("/student").status());
            equal(200, a.get("/student").status());
            equal(401, new Browser(base).login("student", "pw.user", "first-password").status());
            equal(303, new Browser(base).login("student", "pw.user", "second-password").status());
        });
        test("Signing in with the demo password shows a warning until it is changed", () -> {
            check(teacher.get("/teacher").body().contains("demo password"), "no warning");
            check(!new Browser(base).get("/login").body().contains("demo password that is published"), "warning on login page");
        });
        test("Log out ends the session on the server", () -> {
            Browser b = new Browser(base);
            b.login("student", "student2", "student123");
            String oldCookie = b.cookie();
            equal(200, b.get("/student").status());
            equal(303, b.post("/logout").status());
            check(b.cookie() == null, "cookie kept");
            Browser replay = new Browser(base);
            replay.cookie = oldCookie;
            equal(303, replay.get("/student").status());
            equal(405, b.get("/logout").status());
        });
        test("Five wrong passwords lock sign-in for that ID, even with the right password", () -> {
            Browser b = new Browser(base);
            for (int i = 0; i < 5; i++) {
                equal(401, b.login("student", "student2", "wrong-" + i).status());
            }
            equal(429, b.login("student", "student2", "student123").status());
            equal(200, new Browser(base).get("/login").status());
        });

        // ------------------------------------------------------------------ web server hardening
        test("Only the stylesheet is served as a file; no script or data files are reachable", () -> {
            Reply css = anonymous.get("/style.css");
            equal(200, css.status());
            check(css.header("Content-Type").startsWith("text/css"), css.header("Content-Type"));
            for (String path : List.of("/app.js", "/index.html", "/questions.txt", "/data/users.txt",
                    "/data/attempts.txt", "/src/AppHandler.java", "/api/options", "/web/style.css")) {
                equal(404, anonymous.get(path).status());
            }
        });
        test("Pages forbid scripts with a Content-Security-Policy and contain no script code", () -> {
            Reply r = student1.get("/student");
            String csp = r.header("Content-Security-Policy");
            check(csp.contains("default-src 'none'") && !csp.contains("script-src") && !csp.contains("'unsafe-eval'"), csp);
            equal("DENY", r.header("X-Frame-Options"));
            equal("nosniff", r.header("X-Content-Type-Options"));
            equal("same-origin", r.header("Referrer-Policy"));
            equal("no-store", r.header("Cache-Control"));
            for (String page : ALL_PAGES) {
                String lower = page.toLowerCase();
                check(!lower.contains("<script") && !lower.contains("javascript:") && !lower.contains(" onclick=")
                        && !lower.contains(" onchange=") && !lower.contains(" onload="), "script found in a page");
            }
            check(ALL_PAGES.size() > 50, "too few pages checked: " + ALL_PAGES.size());
        });
        test("Unknown pages give 404 and wrong methods 405", () -> {
            equal(404, student1.get("/nothing-here").status());
            equal(405, student1.get("/student/quiz/answer").status());
            equal(405, teacher.get("/teacher/questions/mcq").status());
        });

        // ------------------------------------------------------------------ restart
        test("Accounts, teacher questions and results are all still there after a restart", () -> {
            int questions = bank.size();
            int saved = attempts.size();
            stop();
            start();
            check(bank.size() == questions, "questions: " + bank.size() + " vs " + questions);
            equal(saved, attempts.size());
            Browser t = new Browser(base);
            equal(303, t.login("teacher", "teacher", "teacher123").status());
            equal(403, t.get("/student").status());
            Reply list = t.get("/teacher/results");
            check(list.body().contains("student1") && list.body().contains("Submitted"), "old result missing");
            check(list.body().contains("Auto-submitted (time expired)"), "old auto result missing");
            check(t.get("/teacher/questions").body().contains("Which operator means logical OR | in Java?"), "question lost");
            Browser s = new Browser(base);
            equal(303, s.login("student", "student1", "student123").status());
            check(s.get("/student/results").body().contains(quizId[0]), "student history lost");
            equal(303, new Browser(base).login("student", "1MJ25AI005", "a-long-password").status());
            Reply setup = s.get("/student/setup");
            check(setup.body().contains("Teacher Topic"), "teacher category missing after restart");
            equal(0, manager.activeQuizzes().size());
        });
        stop();

        System.out.println();
        System.out.println("Integration tests passed: " + passed + ", failed: " + failed);
        System.exit(failed == 0 ? 0 : 1);
    }

    // ---------------------------------------------------------------------- helpers

    private static void start() throws Exception {
        bank = QuestionBank.load(Path.of("questions.txt"));
        bank.useTeacherFile(dataDir.resolve("teacher-questions.txt"));
        UserStore users = UserStore.open(dataDir.resolve("users.txt"));
        attempts = AttemptStore.open(dataDir.resolve("attempts.txt"));
        manager = new QuizManager(bank, attempts, 5, 40);
        server = new WebServer(0, manager, users, attempts, Path.of("web"), true);
        server.start();
        base = "http://127.0.0.1:" + server.getPort();
    }

    private static void stop() {
        server.stop();
        manager.shutdown();
    }

    private static Map<String, String> orderedForm(String... pairs) {
        Map<String, String> form = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            form.put(pairs[i], pairs[i + 1]);
        }
        return form;
    }

    /** Sends text to the server exactly as written, which lets a test choose the Host header. */
    private static String rawRequest(String text) throws IOException {
        try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), server.getPort())) {
            socket.setSoTimeout(5000);
            OutputStream out = socket.getOutputStream();
            out.write(text.getBytes(StandardCharsets.US_ASCII));
            out.flush();
            InputStream in = socket.getInputStream();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void test(String name, Body body) {
        try {
            body.run();
            passed++;
            System.out.println("PASS  " + name);
        } catch (Throwable e) {
            failed++;
            System.out.println("FAIL  " + name + " -> " + e);
            if (!(e instanceof AssertionError)) {
                e.printStackTrace(System.out);
            }
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void equal(Object expected, Object actual) {
        check(expected.equals(actual), "expected " + expected + " but was " + actual);
    }
}
