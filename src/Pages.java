import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Builds every page as HTML text. The pages contain no scripts: buttons are forms and links,
 * and the countdown is drawn by CSS from the remaining time that the Java server gives out.
 * Every piece of text that came from a user goes through esc(), so it cannot inject markup.
 */
public final class Pages {

    private static final DateTimeFormatter DATE_TIME =
            DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm", Locale.ENGLISH).withZone(ZoneId.systemDefault());

    /** Who is looking at the page. Null in the places where nobody is signed in. */
    public record Viewer(User user, String csrfToken, boolean demoPassword) {
    }

    private Pages() {
    }

    // =====================================================================
    // Shared pieces
    // =====================================================================

    public static String esc(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (char c : text.toCharArray()) {
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    private static String page(String title, Viewer viewer, String active, String head, String body) {
        StringBuilder html = new StringBuilder(4096);
        html.append("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n<meta charset=\"utf-8\">\n")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n")
                .append("<title>").append(esc(title)).append(" - Quiz App</title>\n")
                .append("<link rel=\"stylesheet\" href=\"/style.css\">\n").append(head)
                .append("</head>\n<body>\n<header class=\"topbar\"><div class=\"topbar-inner\">")
                .append("<span class=\"brand\">Quiz App with a Countdown Timer</span>");
        if (viewer != null) {
            User user = viewer.user();
            html.append("<span class=\"who\"><span class=\"role-badge ").append(user.role().name().toLowerCase(Locale.ROOT))
                    .append("\">").append(user.role().getLabel()).append("</span> ")
                    .append(esc(user.displayName())).append(" (").append(esc(user.id())).append(")</span>");
        } else {
            html.append("<span class=\"brand-note\">Java Micro Project</span>");
        }
        html.append("</div>");
        if (viewer != null) {
            html.append("<nav class=\"nav\" aria-label=\"Main\">");
            if (viewer.user().role() == Role.STUDENT) {
                navLink(html, "/student", "Home", "home", active);
                navLink(html, "/student/setup", "Take a quiz", "quiz", active);
                navLink(html, "/student/results", "My results", "results", active);
            } else {
                navLink(html, "/teacher", "Dashboard", "home", active);
                navLink(html, "/teacher/questions", "Questions", "questions", active);
                navLink(html, "/teacher/results", "Student results", "results", active);
            }
            navLink(html, "/account", "Account", "account", active);
            html.append("<form method=\"post\" action=\"/logout\" class=\"inline\">").append(csrf(viewer))
                    .append("<button class=\"nav-button\">Log out</button></form></nav>");
        }
        html.append("</header>\n<main>\n");
        if (viewer != null && viewer.demoPassword()) {
            html.append("<p class=\"message warn\" role=\"alert\">You signed in with a demo password that is published ")
                    .append("in the README. Please <a href=\"/account\">change it</a>.</p>");
        }
        html.append(body).append("\n</main>\n</body>\n</html>\n");
        return html.toString();
    }

    private static void navLink(StringBuilder html, String href, String label, String key, String active) {
        html.append("<a href=\"").append(href).append('"')
                .append(key.equals(active) ? " class=\"current\" aria-current=\"page\"" : "")
                .append('>').append(label).append("</a>");
    }

    private static String csrf(Viewer viewer) {
        return "<input type=\"hidden\" name=\"csrf\" value=\"" + esc(viewer.csrfToken()) + "\">";
    }

    private static String error(String message) {
        return message == null || message.isEmpty() ? ""
                : "<p class=\"message\" role=\"alert\">" + esc(message) + "</p>";
    }

    private static String info(String message) {
        return message == null || message.isEmpty() ? ""
                : "<p class=\"message ok\" role=\"status\">" + esc(message) + "</p>";
    }

    public static String formatTime(long millis) {
        long total = Math.max(0, (millis + 999) / 1000);
        return String.format(Locale.ROOT, "%02d:%02d", total / 60, total % 60);
    }

    private static String describeDuration(long seconds) {
        long m = seconds / 60;
        long s = seconds % 60;
        StringBuilder out = new StringBuilder();
        if (m > 0) {
            out.append(m).append(" min");
        }
        if (s > 0 || m == 0) {
            out.append(out.length() > 0 ? " " : "").append(s).append(" sec");
        }
        return out.toString();
    }

    private static String percent(double value) {
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString() + "%";
    }

    private static String date(long epochMillis) {
        return DATE_TIME.format(Instant.ofEpochMilli(epochMillis));
    }

    private static String selectedIf(boolean condition) {
        return condition ? " selected" : "";
    }

    private static String value(Map<String, String> values, String name) {
        return esc(values.getOrDefault(name, ""));
    }

    private static String answerLabel(Question q, int index) {
        if (index < 0) {
            return "Not answered";
        }
        String text = q.getOptions().get(index);
        return q instanceof MultipleChoiceQuestion ? "ABCD".charAt(index) + ". " + text : text;
    }

    // =====================================================================
    // Pages for people who are not signed in
    // =====================================================================

    public static String login(String selectedRole, String errorText, String infoText, boolean canRegister) {
        boolean teacher = "teacher".equals(selectedRole);
        StringBuilder b = new StringBuilder();
        b.append("<section class=\"card narrow\"><h1>Sign in</h1>")
                .append("<p class=\"lead\">Choose your role and enter your ID and password.</p>")
                .append(info(infoText)).append(error(errorText))
                .append("<form method=\"post\" action=\"/login\" class=\"stack\" autocomplete=\"off\">")
                .append("<fieldset class=\"roles\"><legend>I am a</legend>")
                .append("<label class=\"choice\"><input type=\"radio\" name=\"role\" value=\"student\"")
                .append(teacher ? "" : " checked").append("> Student</label>")
                .append("<label class=\"choice\"><input type=\"radio\" name=\"role\" value=\"teacher\"")
                .append(teacher ? " checked" : "").append("> Teacher</label></fieldset>")
                .append("<label class=\"field\">ID<input name=\"username\" maxlength=\"20\" required autofocus></label>")
                .append("<label class=\"field\">Password<input type=\"password\" name=\"password\" maxlength=\"100\" required></label>")
                .append("<p class=\"note\">The role you pick must match the account. It does not give access by itself.</p>")
                .append("<button class=\"btn primary\">Sign in</button></form>");
        if (canRegister) {
            b.append("<p class=\"after\">New student? <a href=\"/register\">Create a student account</a>.</p>");
        }
        b.append("</section>");
        return page("Sign in", null, "", "", b.toString());
    }

    public static String register(String errorText, Map<String, String> values) {
        String body = "<section class=\"card narrow\"><h1>Create a student account</h1>"
                + "<p class=\"lead\">Your ID is how your teacher recognises your quiz results. "
                + "Teacher accounts cannot be created here.</p>" + error(errorText)
                + "<form method=\"post\" action=\"/register\" class=\"stack\" autocomplete=\"off\">"
                + "<label class=\"field\">Student ID (3 to 20 letters, digits, . - _)"
                + "<input name=\"username\" maxlength=\"20\" required value=\"" + value(values, "username") + "\"></label>"
                + "<label class=\"field\">Full name"
                + "<input name=\"name\" maxlength=\"40\" required value=\"" + value(values, "name") + "\"></label>"
                + "<label class=\"field\">Password (at least " + UserStore.MIN_PASSWORD_LENGTH + " characters)"
                + "<input type=\"password\" name=\"password\" maxlength=\"100\" required></label>"
                + "<label class=\"field\">Repeat password"
                + "<input type=\"password\" name=\"confirm\" maxlength=\"100\" required></label>"
                + "<div class=\"actions\"><a class=\"btn\" href=\"/login\">Back to sign in</a>"
                + "<button class=\"btn primary\">Create account</button></div></form></section>";
        return page("Create account", null, "", "", body);
    }

    // =====================================================================
    // Pages for both roles
    // =====================================================================

    public static String account(Viewer viewer, String errorText, String infoText) {
        User user = viewer.user();
        String body = "<section class=\"card narrow\"><h1>Your account</h1>"
                + "<dl class=\"facts\"><div><dt>ID</dt><dd>" + esc(user.id()) + "</dd></div>"
                + "<div><dt>Name</dt><dd>" + esc(user.displayName()) + "</dd></div>"
                + "<div><dt>Role</dt><dd>" + user.role().getLabel() + "</dd></div></dl>"
                + "<h2>Change password</h2>" + info(infoText) + error(errorText)
                + "<form method=\"post\" action=\"/account/password\" class=\"stack\" autocomplete=\"off\">" + csrf(viewer)
                + "<label class=\"field\">Current password<input type=\"password\" name=\"current\" maxlength=\"100\" required></label>"
                + "<label class=\"field\">New password (at least " + UserStore.MIN_PASSWORD_LENGTH + " characters)"
                + "<input type=\"password\" name=\"password\" maxlength=\"100\" required></label>"
                + "<label class=\"field\">Repeat new password<input type=\"password\" name=\"confirm\" maxlength=\"100\" required></label>"
                + "<button class=\"btn primary\">Change password</button></form></section>";
        return page("Account", viewer, "account", "", body);
    }

    public static String errorPage(Viewer viewer, int status, String message) {
        String title = switch (status) {
            case 401 -> "Sign in required";
            case 403 -> "Access denied";
            case 404 -> "Page not found";
            case 405 -> "Method not allowed";
            case 429 -> "Please wait";
            default -> "Something went wrong";
        };
        String home = viewer == null ? "/login" : viewer.user().role().getHomePath();
        String body = "<section class=\"card narrow\"><h1>" + esc(title) + "</h1><p>" + esc(message) + "</p>"
                + "<a class=\"btn primary\" href=\"" + home + "\">"
                + (viewer == null ? "Go to sign in" : "Back to my home page") + "</a></section>";
        return page(title, viewer, "", "", body);
    }

    // =====================================================================
    // Student pages
    // =====================================================================

    public static String studentHome(Viewer viewer, Quiz active, List<Attempt> recent) {
        StringBuilder b = new StringBuilder();
        b.append("<section class=\"card\"><h1>Welcome, ").append(esc(viewer.user().displayName())).append("</h1>")
                .append("<p class=\"lead\">Test your knowledge of Java and web technologies against the clock. ")
                .append("Choose a topic, answer the questions and get your score as soon as you submit.</p>");
        if (active != null) {
            b.append("<p class=\"banner\">You have a quiz in progress (").append(active.getQuestions().size())
                    .append(" questions, ").append(formatTime(active.getRemainingMillis()))
                    .append(" left when this page loaded).</p><div class=\"actions left\">")
                    .append("<a class=\"btn primary\" href=\"/student/quiz?id=").append(active.getId())
                    .append("&amp;q=0\">Resume quiz</a></div>");
        } else {
            b.append("<h2>Basic instructions</h2><ol class=\"rules\">")
                    .append("<li>Select a category, difficulty level and number of questions.</li>")
                    .append("<li>The countdown starts as soon as the quiz begins.</li>")
                    .append("<li>Move between questions freely using Previous, Next or the question numbers.</li>")
                    .append("<li>The quiz is submitted automatically when the time reaches zero.</li></ol>")
                    .append("<a class=\"btn primary\" href=\"/student/setup\">Start Quiz</a>");
        }
        b.append("</section><section class=\"card\"><h2>Your latest results</h2>");
        if (recent.isEmpty()) {
            b.append("<p>You have not finished a quiz yet.</p>");
        } else {
            attemptTable(b, recent.subList(0, Math.min(5, recent.size())), false, null);
            b.append("<p class=\"after\"><a href=\"/student/results\">See all my results</a></p>");
        }
        b.append("</section>");
        return page("Home", viewer, "home", "", b.toString());
    }

    /** Values shown on the quiz set-up page. */
    public record Setup(Collection<String> categories, List<String> difficulties, int[] counts,
                        String category, String difficulty, int count, int availableQuestions,
                        long durationSeconds, int passPercentage, int secondsPerQuestion,
                        String errorText) {
    }

    public static String setup(Viewer viewer, Setup s) {
        StringBuilder b = new StringBuilder();
        b.append("<section class=\"card\"><h1>Quiz instructions</h1>").append(error(s.errorText()))
                .append("<form method=\"post\" action=\"/student/quiz/start\" class=\"setupform\">").append(csrf(viewer))
                .append("<div class=\"setup\"><label>Category <select name=\"category\">")
                .append("<option value=\"All\"").append(selectedIf(QuestionBank.ALL.equals(s.category())))
                .append(">All categories</option>");
        for (String c : s.categories()) {
            b.append("<option value=\"").append(esc(c)).append('"').append(selectedIf(c.equals(s.category())))
                    .append('>').append(esc(c)).append("</option>");
        }
        b.append("</select></label><label>Difficulty <select name=\"difficulty\"><option value=\"All\"")
                .append(selectedIf(QuestionBank.ALL.equals(s.difficulty()))).append(">Mixed (all levels)</option>");
        for (String d : s.difficulties()) {
            b.append("<option value=\"").append(esc(d)).append('"').append(selectedIf(d.equals(s.difficulty())))
                    .append('>').append(esc(d)).append("</option>");
        }
        b.append("</select></label><label>Number of questions <select name=\"count\">");
        for (int c : s.counts()) {
            b.append("<option").append(selectedIf(c == s.count())).append('>').append(c).append("</option>");
        }
        b.append("</select></label></div>")
                .append("<div class=\"actions left\"><button class=\"btn\" formmethod=\"get\" formaction=\"/student/setup\">")
                .append("Update summary</button></div>")
                .append("<dl class=\"summary\"><div><dt>Questions</dt><dd>").append(s.availableQuestions()).append("</dd></div>")
                .append("<div><dt>Time allotted</dt><dd>").append(describeDuration(s.durationSeconds())).append("</dd></div>")
                .append("<div><dt>Pass mark</dt><dd>").append(s.passPercentage()).append("%</dd></div></dl>");
        if (s.availableQuestions() < s.count()) {
            b.append("<p class=\"note\">Only ").append(s.availableQuestions())
                    .append(" questions match this selection, so the quiz will be shorter than requested.</p>");
        }
        b.append("<h2>Question format</h2><p>Each question is either multiple choice with four options or true or false. ")
                .append("Only one option is correct.</p><h2>Rules</h2><ul class=\"rules\">")
                .append("<li>Easy questions carry 1 mark, Medium 2 marks and Hard 3 marks.</li>")
                .append("<li>There is no negative marking. An unanswered question scores zero.</li>")
                .append("<li>You get ").append(s.secondsPerQuestion())
                .append(" seconds for each question, as one common timer for the whole quiz.</li>")
                .append("<li>Refreshing the page or changing questions does not reset the timer.</li></ul>")
                .append("<h2>Submitting answers</h2><p>An answer is saved as soon as you select it. Press ")
                .append("<strong>Submit Quiz</strong> and confirm when you have finished. If the time runs out first, ")
                .append("the saved answers are submitted automatically.</p>")
                .append("<div class=\"actions\"><a class=\"btn\" href=\"/student\">Back</a>")
                .append("<button class=\"btn primary\"").append(s.availableQuestions() == 0 ? " disabled" : "")
                .append(">Begin Quiz</button></div></form></section>");
        return page("Take a quiz", viewer, "quiz", "", b.toString());
    }

    // ---------- the quiz itself ----------

    private static final String NORMAL_TONE = "border-color:#24568f;background:#e8eff8;color:#1f2d4a";
    private static final String WARNING_TONE = "border-color:#c27c0e;background:#fdf3e1;color:#8a5300";
    private static final String CRITICAL_TONE = "border-color:#9b2c2c;background:#9b2c2c;color:#fff";

    /**
     * CSS that draws the countdown without any script. The server gives the exact time left;
     * the stylesheet animates a number from that value down to zero, one step per second, and
     * changes the colour when a quarter of the time or ten seconds remain. Every new page
     * starts the animation again from the server's value, so the clock cannot drift.
     */
    private static String timerStyle(long remainingMillis, long totalMillis) {
        long seconds = (remainingMillis + 999) / 1000;
        StringBuilder css = new StringBuilder("<style>");
        css.append("@property --left{syntax:\"<integer>\";inherits:false;initial-value:").append(seconds).append("}")
                .append("@property --mm{syntax:\"<integer>\";inherits:false;initial-value:0}")
                .append("@property --ss{syntax:\"<integer>\";inherits:false;initial-value:0}")
                // 0.49 instead of 0.5 so that a rounding tie can never happen
                .append(".qa-clock{--mm:calc(var(--left)/60 - 0.49);--ss:calc(var(--left) - var(--mm)*60);")
                .append("counter-reset:mm var(--mm) ss var(--ss)}")
                .append(".qa-clock::after{content:counter(mm,decimal-leading-zero) \":\" counter(ss,decimal-leading-zero)}");
        if (seconds > 0) {
            double delay = (seconds * 1000.0 - remainingMillis) / 1000.0;
            css.append("@keyframes qa-count{from{--left:").append(seconds).append("}to{--left:0}}")
                    .append(".qa-clock{animation:qa-count ").append(seconds).append("s steps(").append(seconds)
                    .append(",end) -").append(String.format(Locale.ROOT, "%.3f", delay)).append("s forwards}");
        } else {
            css.append(".qa-clock{--left:0}");
        }

        // Colour changes (and the last-seconds message) happen at fixed moments of the countdown.
        long warnAt = totalMillis / 4;
        long criticalAt = 10_000;
        boolean warningStage = warnAt > criticalAt;
        String start = NORMAL_TONE;
        StringBuilder frames = new StringBuilder();
        StringBuilder warnFrames = new StringBuilder();
        boolean messageNow = remainingMillis <= criticalAt;
        String last;
        if (messageNow) {
            start = CRITICAL_TONE;
            last = CRITICAL_TONE;
        } else {
            last = CRITICAL_TONE;
            if (warningStage && remainingMillis <= warnAt) {
                start = WARNING_TONE;
            } else if (warningStage) {
                frames.append(frame(remainingMillis, warnAt, WARNING_TONE));
            }
            frames.append(frame(remainingMillis, criticalAt, CRITICAL_TONE));
            warnFrames.append(frame(remainingMillis, criticalAt, "opacity:1"));
        }
        if (remainingMillis > 0) {
            css.append("@keyframes qa-tone{0%{").append(start).append("}").append(frames)
                    .append("100%{").append(last).append("}}")
                    .append(".qa-tone{animation:qa-tone ")
                    .append(String.format(Locale.ROOT, "%.3f", remainingMillis / 1000.0))
                    .append("s step-end forwards}");
            if (messageNow) {
                css.append(".qa-warn{opacity:1}");
            } else {
                css.append("@keyframes qa-warn{0%{opacity:0}").append(warnFrames).append("100%{opacity:1}}")
                        .append(".qa-warn{animation:qa-warn ")
                        .append(String.format(Locale.ROOT, "%.3f", remainingMillis / 1000.0))
                        .append("s step-end forwards}");
            }
        } else {
            css.append(".qa-tone{").append(CRITICAL_TONE).append("}.qa-warn{opacity:1}");
        }
        return css.append("</style>\n").toString();
    }

    private static String frame(long remainingMillis, long thresholdMillis, String properties) {
        double at = (remainingMillis - thresholdMillis) * 100.0 / remainingMillis;
        return String.format(Locale.ROOT, "%.4f%%{", at) + properties + "}";
    }

    private static String timerHead(Quiz quiz) {
        long remaining = quiz.getRemainingMillis();
        // When the time is up the browser opens the result page; the server then submits the quiz if needed.
        return "<meta http-equiv=\"refresh\" content=\"" + ((remaining + 999) / 1000) + ";url=/student/quiz/result?id="
                + quiz.getId() + "\">\n" + timerStyle(remaining, quiz.getDurationMillis());
    }

    private static String timerBox(Quiz quiz) {
        return "<div class=\"timer qa-tone\" role=\"timer\" aria-label=\"Time remaining when this page loaded: "
                + formatTime(quiz.getRemainingMillis()) + "\"><span class=\"timer-label\">Time remaining</span>"
                + "<span class=\"timer-value qa-clock\"></span></div>";
    }

    public static String quiz(Viewer viewer, Quiz quiz, int index, String errorText) {
        List<Question> questions = quiz.getQuestions();
        int[] answers = quiz.getAnswers();
        int total = questions.size();
        int answered = quiz.getAnsweredCount();
        Question q = questions.get(index);
        String base = "/student/quiz?id=" + quiz.getId() + "&amp;q=";

        StringBuilder b = new StringBuilder();
        b.append(error(errorText)).append("<div class=\"statusbar\"><div class=\"status-text\"><strong>Question ")
                .append(index + 1).append(" of ").append(total).append("</strong><span>").append(answered)
                .append(" answered, ").append(total - answered).append(" unanswered</span></div>")
                .append(timerBox(quiz)).append("</div><div class=\"progress\" aria-hidden=\"true\"><div style=\"width:")
                .append(String.format(Locale.ROOT, "%.1f", answered * 100.0 / total)).append("%\"></div></div>")
                .append("<p class=\"time-warning qa-warn\" aria-live=\"assertive\">Less than 10 seconds left.</p>")
                .append("<div class=\"quiz-layout\"><div class=\"card question-card\"><p class=\"meta\">")
                .append(esc(q.getCategory())).append("  |  ").append(q.getDifficulty().getLabel()).append("  |  ")
                .append(q.getTypeLabel()).append("  |  ").append(q.getMarks()).append(q.getMarks() == 1 ? " mark" : " marks")
                .append("</p><form method=\"post\" action=\"/student/quiz/answer\">").append(csrf(viewer))
                .append("<input type=\"hidden\" name=\"id\" value=\"").append(quiz.getId()).append("\">")
                .append("<input type=\"hidden\" name=\"q\" value=\"").append(index).append("\">")
                .append("<fieldset><legend>").append(esc(q.getText())).append("</legend>");
        for (int i = 0; i < q.getOptions().size(); i++) {
            boolean chosen = answers[index] == i;
            b.append("<button class=\"option").append(chosen ? " selected" : "").append("\" name=\"option\" value=\"")
                    .append(i).append("\" aria-pressed=\"").append(chosen).append("\">")
                    .append("<span class=\"label\">").append(esc(q.getOptions().get(i))).append("</span></button>");
        }
        b.append("</fieldset><button class=\"link\" name=\"option\" value=\"-1\"")
                .append(answers[index] == -1 ? " disabled" : "").append(">Clear selection</button></form>")
                .append("<div class=\"actions spread\">");
        if (index > 0) {
            b.append("<a class=\"btn\" href=\"").append(base).append(index - 1).append("\">Previous</a>");
        } else {
            b.append("<span class=\"btn disabled\" aria-disabled=\"true\">Previous</span>");
        }
        if (index < total - 1) {
            b.append("<a class=\"btn primary\" href=\"").append(base).append(index + 1).append("\">Next</a>");
        } else {
            b.append("<span class=\"btn disabled\" aria-disabled=\"true\">Next</span>");
        }
        b.append("</div></div><aside class=\"card palette-card\"><h2>Questions</h2><div class=\"palette\">");
        for (int i = 0; i < total; i++) {
            b.append("<a href=\"").append(base).append(i).append("\" class=\"")
                    .append(answers[i] != -1 ? "answered" : "").append(i == index ? " current" : "")
                    .append("\" aria-label=\"Question ").append(i + 1).append(answers[i] == -1 ? ", unanswered" : ", answered")
                    .append("\">").append(i + 1).append("</a>");
        }
        b.append("</div><ul class=\"legend\"><li><span class=\"key answered\"></span>Answered</li>")
                .append("<li><span class=\"key\"></span>Unanswered</li>")
                .append("<li><span class=\"key current\"></span>Current</li></ul>")
                .append("<a class=\"btn submit\" href=\"/student/quiz/confirm?id=").append(quiz.getId())
                .append("&amp;q=").append(index).append("\">Submit Quiz</a></aside></div>");
        return page("Quiz", viewer, "quiz", timerHead(quiz), b.toString());
    }

    public static String confirm(Viewer viewer, Quiz quiz, int index) {
        int total = quiz.getQuestions().size();
        int answered = quiz.getAnsweredCount();
        int unanswered = total - answered;
        String body = "<section class=\"card narrow\"><h1>Submit the quiz?</h1>"
                + "<p>You have answered " + answered + " of " + total + " questions"
                + (unanswered > 0 ? " (" + unanswered + " unanswered)" : "")
                + ". You cannot change answers after submitting.</p>"
                + "<div class=\"timer qa-tone inline-timer\" role=\"timer\"><span class=\"timer-label\">Time remaining</span>"
                + "<span class=\"timer-value qa-clock\"></span></div>"
                + "<form method=\"post\" action=\"/student/quiz/submit\">" + csrf(viewer)
                + "<input type=\"hidden\" name=\"id\" value=\"" + quiz.getId() + "\">"
                + "<div class=\"actions\"><a class=\"btn\" href=\"/student/quiz?id=" + quiz.getId() + "&amp;q=" + index
                + "\">Continue Quiz</a><button class=\"btn primary\">Yes, Submit</button></div></form></section>";
        return page("Submit quiz", viewer, "quiz", timerHead(quiz), body);
    }

    // ---------- results ----------

    private static void attemptTable(StringBuilder b, List<Attempt> attempts, boolean forTeacher,
                                     Map<String, User> names) {
        b.append("<div class=\"tablewrap\"><table class=\"table\"><thead><tr>");
        if (forTeacher) {
            b.append("<th>Student ID</th><th>Name</th>");
        }
        b.append("<th>Quiz</th><th>Finished</th><th>Status</th><th>Score</th><th>Percent</th><th>Result</th><th></th></tr></thead><tbody>");
        for (Attempt a : attempts) {
            Result r = a.getResult();
            b.append("<tr>");
            if (forTeacher) {
                User u = names.get(a.getStudentId().toLowerCase(Locale.ROOT));
                b.append("<td>").append(esc(a.getStudentId())).append("</td><td>")
                        .append(u == null ? "-" : esc(u.displayName())).append("</td>");
            }
            b.append("<td>").append(esc(a.getCategory().equals(QuestionBank.ALL) ? "All categories" : a.getCategory()))
                    .append(" / ").append(esc(a.getDifficulty().equals(QuestionBank.ALL) ? "Mixed" : a.getDifficulty()))
                    .append("</td><td>").append(date(a.getSubmittedAtMillis())).append("</td><td>")
                    .append(esc(a.getStatusLabel())).append("</td><td>").append(r.getMarksObtained()).append(" / ")
                    .append(r.getTotalMarks()).append("</td><td>").append(percent(r.getPercentage())).append("</td><td>")
                    .append("<span class=\"pill ").append(r.isPassed() ? "pass" : "fail").append("\">")
                    .append(r.isPassed() ? "Pass" : "Fail").append("</span></td><td><a href=\"")
                    .append(forTeacher ? "/teacher/results/view?id=" : "/student/results/view?id=")
                    .append(a.getId()).append("\">View</a></td></tr>");
        }
        b.append("</tbody></table></div>");
    }

    public static String studentResults(Viewer viewer, List<Attempt> attempts) {
        StringBuilder b = new StringBuilder("<section class=\"card\"><h1>My results</h1>");
        if (attempts.isEmpty()) {
            b.append("<p>You have not finished a quiz yet. <a href=\"/student/setup\">Take a quiz</a>.</p>");
        } else {
            b.append("<p class=\"lead\">Only you and your teacher can see these results.</p>");
            attemptTable(b, attempts, false, null);
        }
        b.append("</section>");
        return page("My results", viewer, "results", "", b.toString());
    }

    /** One finished attempt with the full answer review. Used by the student and the teacher. */
    public static String result(Viewer viewer, Attempt attempt, User student, boolean forTeacher) {
        Result r = attempt.getResult();
        StringBuilder b = new StringBuilder("<section class=\"card\"><h1>Quiz result</h1>");
        if (forTeacher) {
            b.append("<p><a href=\"/teacher/results\">&larr; All results</a></p>");
        }
        b.append("<dl class=\"facts\">");
        if (forTeacher) {
            b.append("<div><dt>Student</dt><dd>").append(student == null ? "-" : esc(student.displayName()))
                    .append(" (").append(esc(attempt.getStudentId())).append(")</dd></div>");
        }
        b.append("<div><dt>Quiz</dt><dd>")
                .append(esc(attempt.getCategory().equals(QuestionBank.ALL) ? "All categories" : attempt.getCategory()))
                .append(" / ").append(esc(attempt.getDifficulty().equals(QuestionBank.ALL) ? "Mixed" : attempt.getDifficulty()))
                .append("</dd></div><div><dt>Status</dt><dd>").append(esc(attempt.getStatusLabel()))
                .append("</dd></div><div><dt>Started</dt><dd>").append(date(attempt.getStartedAtMillis()))
                .append("</dd></div><div><dt>Finished</dt><dd>").append(date(attempt.getSubmittedAtMillis()))
                .append("</dd></div></dl>");
        if (r.isAutoSubmitted()) {
            b.append("<p class=\"banner\">Time expired. The quiz was submitted automatically.</p>");
        }
        b.append("<div class=\"score\"><div><span class=\"score-value\">").append(percent(r.getPercentage()))
                .append("</span><span class=\"score-sub\">Final marks: ").append(r.getMarksObtained()).append(" out of ")
                .append(r.getTotalMarks()).append("  (pass mark ").append(r.getPassPercentage()).append("%)</span></div>")
                .append("<span class=\"verdict ").append(r.isPassed() ? "pass" : "fail").append("\">")
                .append(r.isPassed() ? "PASS" : "FAIL").append("</span></div>")
                .append("<dl class=\"summary five\"><div><dt>Total questions</dt><dd>").append(r.getTotalQuestions())
                .append("</dd></div><div class=\"good\"><dt>Correct</dt><dd>").append(r.getCorrect())
                .append("</dd></div><div class=\"bad\"><dt>Incorrect</dt><dd>").append(r.getIncorrect())
                .append("</dd></div><div><dt>Unanswered</dt><dd>").append(r.getUnanswered())
                .append("</dd></div><div><dt>Time taken</dt><dd>").append(formatTime(r.getTimeTakenMillis()))
                .append("</dd></div></dl>");
        if (!forTeacher) {
            b.append("<div class=\"actions\"><a class=\"btn primary\" href=\"/student/setup\">Take another quiz</a></div>");
        }
        b.append("</section><section class=\"card\"><h2>Answer review</h2><ol class=\"review\">");
        for (QuestionReview review : r.getReviews()) {
            Question q = review.getQuestion();
            String words = switch (review.getStatus()) {
                case CORRECT -> "Correct";
                case INCORRECT -> "Incorrect";
                case UNANSWERED -> "Unanswered";
            };
            int awarded = review.getStatus() == QuestionReview.Status.CORRECT ? q.getMarks() : 0;
            b.append("<li><h3><span class=\"tag ").append(review.getStatus().name()).append("\">").append(words)
                    .append("</span>").append(esc(q.getText())).append("</h3><p class=\"meta\">")
                    .append(esc(q.getCategory())).append("  |  ").append(q.getDifficulty().getLabel()).append("  |  ")
                    .append(q.getTypeLabel()).append("  |  ").append(awarded).append(" of ").append(q.getMarks())
                    .append(q.getMarks() == 1 ? " mark" : " marks").append("</p><p>")
                    .append(forTeacher ? "Student's answer: " : "Your answer: ")
                    .append(esc(answerLabel(q, review.getSelectedIndex()))).append("</p><p>Correct answer: ")
                    .append(esc(answerLabel(q, q.getCorrectIndex()))).append("</p><p class=\"why\">")
                    .append(esc(q.getExplanation())).append("</p></li>");
        }
        b.append("</ol></section>");
        return page(forTeacher ? "Student result" : "Result", viewer, "results", "", b.toString());
    }

    // =====================================================================
    // Teacher pages
    // =====================================================================

    public static String teacherHome(Viewer viewer, int questions, int teacherQuestions, int students,
                                     int attempts, int running) {
        String body = "<section class=\"card\"><h1>Teacher dashboard</h1>"
                + "<dl class=\"summary four\"><div><dt>Questions</dt><dd>" + questions + "</dd></div>"
                + "<div><dt>Added by teachers</dt><dd>" + teacherQuestions + "</dd></div>"
                + "<div><dt>Students</dt><dd>" + students + "</dd></div>"
                + "<div><dt>Finished attempts</dt><dd>" + attempts + "</dd></div></dl>"
                + "<p>" + running + (running == 1 ? " quiz is" : " quizzes are") + " running right now.</p>"
                + "<div class=\"actions left\"><a class=\"btn primary\" href=\"/teacher/questions\">Create questions</a>"
                + "<a class=\"btn\" href=\"/teacher/results\">View student results</a></div></section>";
        return page("Dashboard", viewer, "home", "", body);
    }

    public static String teacherQuestions(Viewer viewer, QuestionBank bank, String formName,
                                          Map<String, String> values, String errorText, String infoText) {
        boolean mcqFailed = "mcq".equals(formName);
        boolean tfFailed = "tf".equals(formName);
        Map<String, String> mcq = mcqFailed ? values : Map.of();
        Map<String, String> tf = tfFailed ? values : Map.of();

        StringBuilder b = new StringBuilder("<section class=\"card\"><h1>Questions</h1>")
                .append(info(infoText)).append("<datalist id=\"categories\">");
        for (String c : bank.getCategories()) {
            b.append("<option value=\"").append(esc(c)).append("\">");
        }
        b.append("</datalist>");
        if (mcqFailed || tfFailed) {
            b.append(error(errorText));
        }
        b.append("<div class=\"twoforms\"><form method=\"post\" action=\"/teacher/questions/mcq\" class=\"stack formbox\">")
                .append(csrf(viewer)).append("<h2>New multiple choice question</h2>");
        commonQuestionFields(b, "m", mcq);
        for (char letter : "ABCD".toCharArray()) {
            b.append("<label class=\"field\">Option ").append(letter).append("<input name=\"opt").append(letter)
                    .append("\" maxlength=\"120\" required value=\"").append(value(mcq, "opt" + letter)).append("\"></label>");
        }
        b.append("<label class=\"field\">Correct answer<select name=\"answer\">");
        for (char letter : "ABCD".toCharArray()) {
            b.append("<option").append(selectedIf(String.valueOf(letter).equals(mcq.get("answer")))).append('>')
                    .append(letter).append("</option>");
        }
        b.append("</select></label>");
        explanationField(b, mcq);
        b.append("<button class=\"btn primary\">Save question</button></form>")
                .append("<form method=\"post\" action=\"/teacher/questions/tf\" class=\"stack formbox\">")
                .append(csrf(viewer)).append("<h2>New true or false question</h2>");
        commonQuestionFields(b, "t", tf);
        b.append("<label class=\"field\">Correct answer<select name=\"answer\"><option")
                .append(selectedIf("True".equals(tf.get("answer")))).append(">True</option><option")
                .append(selectedIf("False".equals(tf.get("answer")))).append(">False</option></select></label>");
        explanationField(b, tf);
        b.append("<button class=\"btn primary\">Save question</button></form></div></section>")
                .append("<section class=\"card\"><h2>All questions (").append(bank.size()).append(")</h2>")
                .append("<div class=\"tablewrap\"><table class=\"table\"><thead><tr><th>#</th><th>Category</th><th>Level</th>")
                .append("<th>Type</th><th>Question</th><th>Correct answer</th><th>Source</th></tr></thead><tbody>");
        int number = 0;
        for (Question q : bank.all()) {
            number++;
            b.append("<tr><td>").append(number).append("</td><td>").append(esc(q.getCategory())).append("</td><td>")
                    .append(q.getDifficulty().getLabel()).append("</td><td>").append(q.getTypeLabel()).append("</td><td>")
                    .append(esc(q.getText())).append("</td><td>").append(esc(answerLabel(q, q.getCorrectIndex())))
                    .append("</td><td>").append(bank.isTeacherCreated(q) ? "Teacher" : "Built-in").append("</td></tr>");
        }
        b.append("</tbody></table></div></section>");
        return page("Questions", viewer, "questions", "", b.toString());
    }

    private static void commonQuestionFields(StringBuilder b, String prefix, Map<String, String> v) {
        b.append("<label class=\"field\">Category<input name=\"category\" list=\"categories\" maxlength=\"40\" required value=\"")
                .append(value(v, "category")).append("\"></label><label class=\"field\">Difficulty<select name=\"difficulty\">");
        for (Difficulty d : Difficulty.values()) {
            b.append("<option value=\"").append(d.getLabel()).append('"')
                    .append(selectedIf(d.getLabel().equals(v.get("difficulty")))).append('>')
                    .append(d.getLabel()).append(" (").append(d.getMarks()).append(d.getMarks() == 1 ? " mark)" : " marks)")
                    .append("</option>");
        }
        b.append("</select></label><label class=\"field\">Question<textarea name=\"text\" rows=\"2\" maxlength=\"300\" required>")
                .append(value(v, "text")).append("</textarea></label>");
    }

    private static void explanationField(StringBuilder b, Map<String, String> v) {
        b.append("<label class=\"field\">Explanation shown after the quiz<textarea name=\"explanation\" rows=\"2\" ")
                .append("maxlength=\"300\" required>").append(value(v, "explanation")).append("</textarea></label>");
    }

    /**
     * @param shown   attempts after the student filter was applied
     * @param running quizzes still in progress after the filter, shown above the finished ones
     * @param users   every account by lower-case ID, to show names
     */
    public static String teacherResults(Viewer viewer, List<User> students, String selectedStudent,
                                        List<Attempt> shown, List<Quiz> running, Map<String, User> users) {
        StringBuilder b = new StringBuilder("<section class=\"card\"><h1>Student results</h1>")
                .append("<form method=\"get\" action=\"/teacher/results\" class=\"filter\"><label>Student <select name=\"student\">")
                .append("<option value=\"\">All students</option>");
        for (User s : students) {
            b.append("<option value=\"").append(esc(s.id())).append('"')
                    .append(selectedIf(s.id().equalsIgnoreCase(selectedStudent))).append('>')
                    .append(esc(s.displayName())).append(" (").append(esc(s.id())).append(")</option>");
        }
        b.append("</select></label><button class=\"btn\">Show</button></form>");

        b.append("<h2>In progress</h2>");
        if (running.isEmpty()) {
            b.append("<p>No quiz is running right now.</p>");
        } else {
            b.append("<div class=\"tablewrap\"><table class=\"table\"><thead><tr><th>Student ID</th><th>Name</th><th>Quiz</th>")
                    .append("<th>Started</th><th>Status</th><th>Answered</th><th>Time left</th></tr></thead><tbody>");
            for (Quiz q : running) {
                User u = users.get(q.getOwnerId().toLowerCase(Locale.ROOT));
                b.append("<tr><td>").append(esc(q.getOwnerId())).append("</td><td>").append(u == null ? "-" : esc(u.displayName()))
                        .append("</td><td>").append(esc(q.getCategory().equals(QuestionBank.ALL) ? "All categories" : q.getCategory()))
                        .append(" / ").append(esc(q.getDifficulty().equals(QuestionBank.ALL) ? "Mixed" : q.getDifficulty()))
                        .append("</td><td>").append(date(q.getStartedAtMillis())).append("</td><td>In progress</td><td>")
                        .append(q.getAnsweredCount()).append(" of ").append(q.getQuestions().size()).append("</td><td>")
                        .append(formatTime(q.getRemainingMillis())).append("</td></tr>");
            }
            b.append("</tbody></table></div>");
        }

        b.append("<h2>Finished attempts</h2>");
        if (shown.isEmpty()) {
            b.append("<p>No finished attempts yet.</p>");
        } else {
            attemptTable(b, shown, true, users);
        }
        b.append("</section>");
        return page("Student results", viewer, "results", "", b.toString());
    }
}
