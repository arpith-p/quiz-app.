# Quiz App with a Countdown Timer

Java micro project by Arpith and Prajwal Chavan. Guide: Shrinidhi Hegde, Assistant Professor.

The quiz logic, timer and scoring are written in Java. The pages use HTML, CSS and JavaScript.
No external libraries or internet connection are needed.

## Run
You need JDK 17 or later and a web browser.

- Windows: double-click `run.bat`
- Linux / macOS: `sh run.sh`

Open http://localhost:8080 in the browser. Press Ctrl+C in the terminal to stop.

Options (add after the command):
- `--port=8081` if port 8080 is busy
- `--secondsPerQuestion=5` for a quick demo of automatic submission (5 questions end in 25 seconds)

## Folders
    src/            Java source code (all classes)
    web/            index.html, style.css, app.js (user interface)
    questions.txt   36 sample questions
    screenshots/    Screenshots of the running application
    test/           Java tests and browser tests
    report/         Project report (DOCX and PDF)
    TESTING.md      Test results

Main classes: `Question`, `Quiz`, `Result`, `TimerManager`, `QuizManager`, `QuestionBank`.

## Adding questions
One question per line in `questions.txt`, fields separated by `|`:

    MCQ|Category|Easy|Question|Option A|Option B|Option C|Option D|B|Explanation
    TF|Category|Hard|Statement|True|Explanation

Restart the application after editing.

## Tests
Java tests (Linux / macOS):

    mkdir -p out-test && javac -d out-test src/*.java test/TestRunner.java && java -cp out-test TestRunner

On Windows use `src\*.java test\TestRunner.java` and `out-test` the same way.

Browser tests (optional; need Python and Playwright):

    pip install playwright
    playwright install chromium
    python test/BrowserTests.py

## Marking
Easy 1 mark, Medium 2, Hard 3. No negative marking. Pass mark is 40%.
# quiz-app.
