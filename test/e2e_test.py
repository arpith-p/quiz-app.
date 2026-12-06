"""End-to-end browser tests for the Quiz App. They drive the real Java server.

Requirements:  pip install playwright  &&  playwright install chromium
Usage (from the project folder):  python3 test/e2e_test.py
The run takes about four minutes because one test waits for a full real countdown.
"""
import json, re, subprocess, sys, time, urllib.request, urllib.parse, urllib.error
from datetime import datetime
from pathlib import Path
from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parent.parent
SHOTS = ROOT / "screenshots"
SHOTS.mkdir(exist_ok=True)
MAIN, FAST = "http://localhost:8080", "http://localhost:8091"
results = []

# Answer key read directly from the data file, independently of the Java code.
KEY = {}
for line in (ROOT / "data/questions.txt").read_text(encoding="utf-8").splitlines():
    if not line or line.startswith("#"):
        continue
    p = line.split("|")
    if p[0] == "MCQ":
        KEY[p[3]] = p[4 + "ABCD".index(p[8])]
    else:
        KEY[p[3]] = p[4]
MARKS = {"Easy": 1, "Medium": 2, "Hard": 3}


def check(condition, message="assertion failed"):
    if not condition:
        raise AssertionError(message)


def test(number, scenario, expected):
    def wrap(fn):
        try:
            observed = fn()
            results.append((number, scenario, expected, observed, "Pass"))
            print(f"PASS {number} {scenario}: {observed}", flush=True)
        except Exception as e:
            results.append((number, scenario, expected, str(e)[:300], "Fail"))
            print(f"FAIL {number} {scenario}: {e}", flush=True)
        return fn
    return wrap


def call(base, path, form=None, method=None, raw=None):
    data = raw if raw is not None else (urllib.parse.urlencode(form).encode() if form is not None else None)
    req = urllib.request.Request(base + path, data=data, method=method)
    try:
        with urllib.request.urlopen(req, timeout=10) as r:
            return r.status, r.read().decode()
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode()


def start_server(*args):
    p = subprocess.Popen(["java", "-cp", "out", "quizapp.QuizApplication", *args], cwd=ROOT,
                         stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
    port = 8080
    for a in args:
        if a.startswith("--port="):
            port = int(a.split("=")[1])
    for _ in range(100):
        if p.poll() is not None:
            raise RuntimeError("server stopped: " + p.stdout.read())
        try:
            call(f"http://localhost:{port}", "/api/options")
            return p
        except OSError:
            time.sleep(0.1)
    raise RuntimeError("server did not start")


def seconds(page):
    m, s = page.inner_text("#time").split(":")
    return int(m) * 60 + int(s)


def quiz_id(page):
    return page.evaluate("sessionStorage.getItem('quizId')")


def server_state(page, base=MAIN):
    return json.loads(call(base, "/api/quiz/state?quizId=" + quiz_id(page))[1])


def begin(page, base=MAIN, count="10", category="All", difficulty="All"):
    page.goto(base)
    page.evaluate("sessionStorage.clear()")
    page.goto(base)
    page.click("#btn-start")
    page.wait_for_selector("#view-instructions:visible")
    page.select_option("#category", category)
    page.select_option("#difficulty", difficulty)
    page.select_option("#count", count)
    page.wait_for_selector("#btn-begin:enabled")
    page.wait_for_timeout(300)
    page.click("#btn-begin")
    page.wait_for_selector("#view-quiz:visible")


def question_text(page):
    return page.inner_text("#question-text").strip()


def choose(page, correct):
    right = KEY[question_text(page)]
    labels = page.locator("#options .option")
    for i in range(labels.count()):
        if (labels.nth(i).inner_text().strip() == right) == correct:
            labels.nth(i).click()
            page.wait_for_timeout(120)
            return i
    raise AssertionError("option not found")


def goto_question(page, i):
    page.locator("#palette button").nth(i).click()


def submit(page):
    page.click("#btn-submit")
    page.click("#btn-confirm")
    page.wait_for_selector("#view-result:visible")


def shot(page, name, full=False):
    page.evaluate("window.scrollTo(0,0)")
    page.wait_for_timeout(150)
    page.screenshot(path=str(SHOTS / name), full_page=full)


build = ROOT / "out"
build.mkdir(exist_ok=True)
sources = [str(p) for p in (ROOT / "src").rglob("*.java")]
subprocess.run(["javac", "-encoding", "UTF-8", "-d", str(build), *sources], check=True, capture_output=True)
main_server = start_server()
fast_server = start_server("--port=8091", "--secondsPerQuestion=2")
started_at = datetime.now()

try:
    with sync_playwright() as pw:
        browser = pw.chromium.launch()
        context = browser.new_context(viewport={"width": 1100, "height": 700}, device_scale_factor=2)
        page = context.new_page()
        page_errors = []
        page.on("pageerror", lambda e: page_errors.append(str(e)))

        @test("T01", "Starting a quiz", "Home page, instructions and quiz open in order")
        def t01():
            page.goto(MAIN)
            check(page.is_visible("#view-home") and page.is_visible("#btn-start"))
            page.set_viewport_size({"width": 1100, "height": 540})
            shot(page, "01_home_page.png", True)
            page.click("#btn-start")
            page.wait_for_selector("#btn-begin:enabled")
            page.wait_for_timeout(300)
            check(page.inner_text("#info-count") == "10")
            check(page.inner_text("#info-time") == "5 min", page.inner_text("#info-time"))
            check(page.inner_text("#info-pass") == "40%")
            shot(page, "02_instructions_page.png", True)
            page.set_viewport_size({"width": 1100, "height": 700})
            page.click("#btn-begin")
            page.wait_for_selector("#view-quiz:visible")
            return "Instructions showed 10 questions, 5 min, 40% pass mark; quiz opened"

        @test("T02", "Loading questions", "10 different questions, each with 2 or 4 options; no answers sent to browser")
        def t02():
            texts = []
            for i in range(10):
                goto_question(page, i)
                texts.append(question_text(page))
                check(page.locator("#options .option").count() in (2, 4))
                check(texts[-1] in KEY)
            check(len(set(texts)) == 10, "repeated question")
            raw = call(MAIN, "/api/quiz/state?quizId=" + quiz_id(page))[1]
            check("correctIndex" not in raw and "explanation" not in raw, "answer leaked")
            goto_question(page, 0)
            return "10 unique questions loaded; running-quiz response held no correct answers"

        @test("T03", "Selecting, changing and clearing an answer", "Selection is saved on the server and shown in the palette")
        def t03():
            page.locator("#options .option").nth(0).click()
            page.wait_for_timeout(250)
            check(server_state(page)["answers"][0] == 0)
            page.locator("#options .option").nth(1).click()
            page.wait_for_timeout(250)
            check(server_state(page)["answers"][0] == 1)
            check("answered" in page.locator("#palette button").nth(0).get_attribute("class"))
            check(page.inner_text("#answered-count") == "1 answered, 9 unanswered")
            page.click("#btn-clear")
            page.wait_for_timeout(250)
            check(server_state(page)["answers"][0] == -1)
            check(page.inner_text("#answered-count") == "0 answered, 10 unanswered")
            return "Saved, changed and cleared correctly; counters updated"

        @test("T04", "Next and Previous navigation", "Moves one question at a time and keeps selections")
        def t04():
            check(page.is_disabled("#btn-prev"))
            first = question_text(page)
            page.locator("#options .option").nth(1).click()
            page.click("#btn-next")
            check(page.inner_text("#position") == "Question 2 of 10")
            check(question_text(page) != first)
            page.click("#btn-prev")
            check(question_text(page) == first)
            check(page.locator("#options input").nth(1).is_checked(), "selection lost")
            goto_question(page, 9)
            check(page.is_disabled("#btn-next"))
            return "Position updated, selection retained, end buttons disabled"

        @test("T05", "Countdown decreases", "Displayed time falls by 1 second per second")
        def t05():
            a = seconds(page); t = time.time()
            page.wait_for_timeout(5000)
            drop, real = a - seconds(page), time.time() - t
            check(abs(drop - real) <= 1.1, f"drop {drop} real {real:.1f}")
            return f"Display fell {drop} s in {real:.1f} s of real time"

        @test("T06", "Timer is not reset by navigation", "Remaining time keeps falling while moving between questions")
        def t06():
            readings = [server_state(page)["remainingMillis"]]
            for i in (0, 5, 2, 9, 1):
                goto_question(page, i)
                page.wait_for_timeout(600)
                readings.append(server_state(page)["remainingMillis"])
            check(all(b < a for a, b in zip(readings, readings[1:])), str(readings))
            check(seconds(page) < 295)
            return f"Server time fell steadily from {readings[0]} ms to {readings[-1]} ms"

        @test("T07", "Page refresh during a quiz", "Same quiz resumes with answers and without extra time")
        def t07():
            before, qid, answers = seconds(page), quiz_id(page), server_state(page)["answers"]
            page.reload()
            page.wait_for_selector("#view-quiz:visible")
            page.wait_for_timeout(300)
            check(quiz_id(page) == qid and seconds(page) <= before)
            check(server_state(page)["answers"] == answers)
            return f"Resumed same quiz; {before} s before refresh, {seconds(page)} s after"

        @test("T08", "Manual submission with confirmation", "Cancel keeps the quiz running; Confirm shows the result")
        def t08():
            begin(page)
            for i in range(4):
                goto_question(page, i); choose(page, True)
            for i in range(4, 7):
                goto_question(page, i); choose(page, False)
            goto_question(page, 3)
            shot(page, "05_question_navigation.png")
            page.click("#btn-submit")
            check("answered 7 of 10" in page.inner_text("#confirm-text"))
            check("3 unanswered" in page.inner_text("#confirm-text"))
            shot(page, "06_submit_confirmation.png")
            page.click("#btn-cancel")
            check(page.is_visible("#view-quiz") and not server_state(page)["submitted"])
            # Expected score worked out here from the data file.
            qs = server_state(page)["questions"]
            global expected_score
            got = sum(MARKS[q["difficulty"]] for q in qs[:4]); total = sum(MARKS[q["difficulty"]] for q in qs)
            expected_score = (got, total)
            submit(page)
            return "Dialog reported 7 answered, 3 unanswered; Cancel and Confirm both behaved correctly"

        @test("T09", "Scoring accuracy", "Marks and percentage match an independent calculation")
        def t09():
            got, total = expected_score
            pct = round(got * 100 / total, 2)
            check(f"Final marks: {got} out of {total}" in page.inner_text("#marks"), page.inner_text("#marks"))
            shown = float(page.inner_text("#percentage").rstrip("%"))
            check(abs(shown - pct) < 0.006, f"{shown} != {pct}")
            check(page.inner_text("#verdict") == ("PASS" if got * 100 >= 40 * total else "FAIL"))
            return f"{got}/{total} marks = {shown}% ({page.inner_text('#verdict')}), matching expected {pct}%"

        @test("T10", "Unanswered questions", "Counted separately and given zero marks")
        def t10():
            check(page.inner_text("#r-unanswered") == "3")
            check(page.locator("#review .tag.UNANSWERED").count() == 3)
            check(page.locator("#review", has_text="Not answered").count() == 1)
            return "3 questions listed as Unanswered with 'Not answered'"

        @test("T11", "Result page", "Totals, status and answer review are displayed")
        def t11():
            v = [page.inner_text(s) for s in ("#r-total", "#r-correct", "#r-incorrect", "#r-unanswered")]
            check(v == ["10", "4", "3", "3"], str(v))
            check(page.locator("#review > li").count() == 10)
            check(page.locator("#review .tag.CORRECT").count() == 4)
            check(page.locator("#review .tag.INCORRECT").count() == 3)
            check(not page.is_visible("#auto-banner"))
            page.set_viewport_size({"width": 1100, "height": 560})
            shot(page, "07_result_page.png")
            page.set_viewport_size({"width": 1100, "height": 700})
            page.locator("#view-result .card").nth(1).screenshot(path=str(SHOTS / "full_answer_review.png"))
            box = page.locator("#view-result .card").nth(1).bounding_box()
            fifth = page.locator("#review > li").nth(4).bounding_box()
            page.screenshot(path=str(SHOTS / "08_answer_review.png"), full_page=True,
                            clip={"x": box["x"], "y": box["y"], "width": box["width"],
                                  "height": fifth["y"] + fifth["height"] - box["y"] + 4})
            page.reload()
            page.wait_for_selector("#view-result:visible")
            return "Total 10, correct 4, incorrect 3, unanswered 3; review listed all 10; result survived refresh"

        @test("T12", "Restarting the quiz", "A new quiz starts with a full timer and no answers")
        def t12():
            old = None
            old = quiz_id(page)
            page.click("#btn-restart")
            page.wait_for_selector("#btn-begin:enabled")
            page.wait_for_timeout(300)
            page.click("#btn-begin")
            page.wait_for_selector("#view-quiz:visible")
            check(quiz_id(page) != old)
            check(seconds(page) >= 299)
            check(page.inner_text("#answered-count") == "0 answered, 10 unanswered")
            return f"New quiz id, timer back at {page.inner_text('#time')}, 0 answered"

        @test("T13", "All correct and nothing answered", "100% PASS and 0% FAIL")
        def t13():
            begin(page, count="5")
            for i in range(5):
                goto_question(page, i); choose(page, True)
            submit(page)
            a = (page.inner_text("#percentage"), page.inner_text("#verdict"))
            begin(page, count="5")
            submit(page)
            b = (page.inner_text("#percentage"), page.inner_text("#verdict"), page.inner_text("#r-unanswered"))
            check(a == ("100%", "PASS"), str(a)); check(b == ("0%", "FAIL", "5"), str(b))
            return "All correct: 100% PASS. Blank paper: 0% FAIL, 5 unanswered"

        @test("T14", "Category and difficulty filters", "Only matching questions; short selections are explained")
        def t14():
            page.goto(MAIN); page.evaluate("sessionStorage.clear()"); page.goto(MAIN)
            page.click("#btn-start"); page.wait_for_selector("#btn-begin:enabled")
            page.select_option("#category", "Java Basics"); page.select_option("#difficulty", "Hard")
            page.wait_for_timeout(400)
            check(page.inner_text("#info-count") == "3" and page.is_visible("#info-note"))
            check(page.inner_text("#info-time") == "1 min 30 sec")
            page.click("#btn-begin"); page.wait_for_selector("#view-quiz:visible")
            qs = server_state(page)["questions"]
            check(len(qs) == 3 and all(q["category"] == "Java Basics" and q["difficulty"] == "Hard" for q in qs))
            return "3 Java Basics / Hard questions, 1 min 30 sec, with an explanatory note"

        @test("T15", "Invalid input to the server", "Clear 4xx error, no crash")
        def t15():
            q = json.loads(call(MAIN, "/api/quiz/start", {"count": "5"})[1])["quizId"]
            cases = [
                ("count 7", call(MAIN, "/api/quiz/start", {"count": "7"}), 400),
                ("count text", call(MAIN, "/api/quiz/start", {"count": "abc"}), 400),
                ("count missing", call(MAIN, "/api/quiz/start", {"category": "All"}), 400),
                ("bad category", call(MAIN, "/api/quiz/start", {"count": "5", "category": "History"}), 400),
                ("bad difficulty", call(MAIN, "/api/preview?count=5&difficulty=Extreme"), 400),
                ("question 99", call(MAIN, "/api/quiz/answer", {"quizId": q, "question": "99", "option": "0"}), 400),
                ("option 9", call(MAIN, "/api/quiz/answer", {"quizId": q, "question": "0", "option": "9"}), 400),
                ("unknown quiz", call(MAIN, "/api/quiz/state?quizId=xyz"), 404),
                ("wrong method", call(MAIN, "/api/quiz/start"), 405),
                ("oversized body", call(MAIN, "/api/quiz/start", raw=b"a=" + b"x" * 9000, method="POST"), 400),
                ("broken encoding", call(MAIN, "/api/quiz/start", raw=b"count=%zz", method="POST"), 400),
                ("private file", call(MAIN, "/config.properties"), 404),
                ("path traversal", call(MAIN, "/../data/questions.txt"), 404),
            ]
            bad = [f"{n}: {r[0]}" for n, r, want in cases if r[0] != want]
            check(not bad, "; ".join(bad))
            check(call(MAIN, "/api/options")[0] == 200)
            return f"All {len(cases)} invalid requests rejected with the expected status; server stayed up"

        @test("T16", "Server unreachable and expired session", "User sees a message; unsaved answer is not shown as saved")
        def t16():
            begin(page)
            page.route("**/api/quiz/answer", lambda r: r.abort())
            page.locator("#options .option").nth(0).click()
            page.wait_for_selector("#message:visible")
            check("not saved" in page.inner_text("#message"))
            check(page.inner_text("#answered-count") == "0 answered, 10 unanswered")
            page.unroute("**/api/quiz/answer")
            page.evaluate("sessionStorage.setItem('quizId','gone')")
            page.reload()
            page.wait_for_selector("#message:visible")
            check("not found" in page.inner_text("#message").lower() and page.is_visible("#view-home"))
            return "Failed save was reported and rolled back; unknown quiz returned the user to Home"

        @test("T17", "Automatic submission after a full real countdown (150 s)", "Warnings appear, quiz submits itself at 00:00, late answers refused")
        def t17():
            begin(page, count="5")
            t0 = time.time()
            check(seconds(page) in (149, 150), page.inner_text("#time"))
            for i in range(2):
                goto_question(page, i); choose(page, True)
            goto_question(page, 2); choose(page, False)
            page.wait_for_timeout(2000)
            shot(page, "03_quiz_interface.png")
            qid = quiz_id(page)
            page.wait_for_selector("#timer.warning", timeout=150000)
            at_warning = page.inner_text("#time")
            shot(page, "04_countdown_warning.png")
            page.wait_for_selector("#timer.critical", timeout=60000)
            at_critical = page.inner_text("#time")
            page.wait_for_timeout(2500)
            shot(page, "09_countdown_critical.png")
            seen = []
            while page.is_visible("#view-quiz") and time.time() - t0 < 170:
                seen.append(page.inner_text("#time")); page.wait_for_timeout(200)
            page.wait_for_selector("#view-result:visible", timeout=5000)
            took = time.time() - t0
            check(all(re.fullmatch(r"\d\d:\d\d", s) for s in seen), "bad time text")
            check(149 <= took <= 153, f"took {took:.1f}")
            check(page.is_visible("#auto-banner"))
            check(page.inner_text("#r-correct") == "2" and page.inner_text("#r-incorrect") == "1")
            check(page.inner_text("#r-unanswered") == "2" and page.inner_text("#r-time") == "02:30")
            late = call(MAIN, "/api/quiz/answer", {"quizId": qid, "question": "3", "option": "0"})
            check(late[0] == 409, str(late))
            check(json.loads(call(MAIN, "/api/quiz/state?quizId=" + qid)[1])["remainingMillis"] == 0)
            page.set_viewport_size({"width": 1100, "height": 560})
            shot(page, "10_auto_submitted_result.png")
            page.set_viewport_size({"width": 1100, "height": 700})
            return (f"Warning at {at_warning}, critical at {at_critical}, auto-submitted after {took:.1f} s; "
                    "2 correct, 1 incorrect, 2 unanswered; late answer got HTTP 409; remaining time 0")

        @test("T18", "Time expires while the confirmation box is open", "Box closes and the quiz is auto-submitted")
        def t18():
            begin(page, FAST, count="5")
            page.click("#btn-submit")
            page.wait_for_selector("#view-result:visible", timeout=15000)
            check(not page.is_visible("#confirm") and page.is_visible("#auto-banner"))
            return "Dialog closed itself and the auto-submitted result was shown (2 s per question server)"

        @test("T19", "Time expires while the server cannot be reached", "Answers stay locked; result appears after reconnection")
        def t19():
            begin(page, FAST, count="5")
            page.route("**/api/quiz/state*", lambda r: r.abort())
            page.wait_for_function("document.getElementById('time').textContent === '00:00'", timeout=15000)
            page.wait_for_timeout(1500)
            check(page.is_visible("#view-quiz") and page.is_disabled("#btn-submit") and page.is_disabled("#btn-next"))
            check(page.locator("#options input").first.is_disabled())
            check(page.inner_text("#time") == "00:00")
            page.unroute("**/api/quiz/state*")
            page.wait_for_selector("#view-result:visible", timeout=5000)
            return "Timer held at 00:00 with all controls disabled; result loaded after reconnection"

        @test("T20", "Browser closed before time expires", "Java server submits the quiz on its own")
        def t20():
            q = json.loads(call(FAST, "/api/quiz/start", {"count": "5"})[1])["quizId"]
            call(FAST, "/api/quiz/answer", {"quizId": q, "question": "0", "option": "0"})
            time.sleep(11.5)
            s = json.loads(call(FAST, "/api/quiz/state?quizId=" + q)[1])
            check(s["submitted"] and s["result"]["autoSubmitted"] and s["remainingMillis"] == 0)
            check(s["result"]["unanswered"] == 4)
            return "Quiz was marked auto-submitted with the one saved answer"

        @test("T21", "Small screen layout (390 px wide)", "No horizontal scrolling on any page")
        def t21():
            m = browser.new_context(viewport={"width": 390, "height": 844}).new_page()
            widths = []
            def w(): widths.append(m.evaluate("document.documentElement.scrollWidth"))
            m.goto(MAIN); w()
            m.click("#btn-start"); m.wait_for_selector("#btn-begin:enabled"); w()
            m.click("#btn-begin"); m.wait_for_selector("#view-quiz:visible"); w()
            m.screenshot(path=str(SHOTS / "mobile_quiz.png"), full_page=True)
            submit(m); w()
            check(max(widths) <= 390, str(widths))
            m.context.close()
            return "Home, instructions, quiz and result all fitted within 390 px"

        @test("T22", "Browser script errors", "No uncaught JavaScript errors during the run")
        def t22():
            check(not page_errors, "; ".join(page_errors))
            return "No uncaught errors"

        browser.close()
finally:
    main_server.terminate()
    fast_server.terminate()

passed = sum(r[4] == "Pass" for r in results)
print(f"\n{passed} of {len(results)} browser tests passed")
java = subprocess.run(["java", "-version"], capture_output=True, text=True).stderr
version = next(l for l in java.splitlines() if "version" in l and "Picked" not in l)
(ROOT / "docs/e2e_results.json").write_text(json.dumps(
    {"date": started_at.strftime("%d %B %Y"), "java": version, "results": results}, indent=1))
sys.exit(0 if passed == len(results) else 1)
