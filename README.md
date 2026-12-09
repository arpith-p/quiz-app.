# Quiz App with a Countdown Timer

Java micro project by Arpith and Prajwal Chavan. Guide: Shrinidhi Hegde, Assistant Professor.

Version 2 adds a **login page with two roles** (Student and Teacher). Everything is written in Java:
the server, the logic, the saving of data and every page (the pages are built by Java code).
There is **no JavaScript and no other programming language**, and no external library or database
server. The only non-Java file in the application is `web/style.css` (styling).

## Run (Windows)
1. Install a JDK, version 17 or later (check with `javac -version` in Command Prompt).
2. Unzip the project and open the `QuizApp` folder.
3. Double-click **`run.bat`**. It compiles the code and starts the server. Keep the window open.
4. Open **http://localhost:8080** in Chrome, Edge or Firefox.
5. Stop the server with Ctrl+C in the window (or close it).

Command Prompt alternative:

    cd path\to\QuizApp
    run.bat --port=8081

Linux / macOS: `sh run.sh`

Options (add after the command): `--port=8081`, `--secondsPerQuestion=5` (quick demo of automatic
submission), `--passPercentage=40`, `--dataDir=data`, `--allowRegistration=false`,
`--addTeacher=ID:password` (see Accounts).

Use a current browser: the countdown is drawn with modern CSS (Chrome/Edge 85+, Firefox 128+, Safari 16.4+).

## Accounts
Demo accounts are created the first time the app starts:

| Role | ID | Password |
|---|---|---|
| Teacher | `teacher` | `teacher123` |
| Student | `student1` | `student123` |
| Student | `student2` | `student123` |

* **Students can create their own account** on the login page ("Create a student account"): they
  choose a Student ID (for example their USN), a name and a password. This is how each student gets
  an ID that their attempts and results are tied to.
* **Teacher accounts cannot be created from the web.** The only way is on the computer running the
  server: `run.bat --addTeacher=mrs.rao:a-long-password` creates a teacher (or resets that teacher's password).
* Passwords are stored as salted PBKDF2 hashes in `data/users.txt`, never as plain text.
* **Change the demo teacher password** (Account page) before sharing the app. The page shows a warning until you do.
* To switch student sign-up off: `--allowRegistration=false`. To reset all accounts to the demo ones, stop the app and delete `data/users.txt`.

On the login page you choose Student or Teacher, then enter ID and password. The choice only has to
agree with the account: a student account cannot sign in as a teacher.

## Student features
* **Home**: resume a running quiz, latest results.
* **Take a quiz**: choose category, difficulty and number of questions (use *Update summary* to refresh
  the question count and time), then *Begin Quiz*. Behaviour is the same as version 1: one common
  countdown, 1/2/3 marks for Easy/Medium/Hard, no negative marking, 40% pass mark, answers are saved the moment
  you click an option, free movement between questions, automatic submission when time runs out.
  Refreshing the page never resets the timer. A student can run one quiz at a time.
* **My results**: only the student's own attempts, with the full answer review.
* Students cannot see questions' correct answers during a quiz, other students' results, or any teacher page.

## Teacher features
* **Dashboard**: question, student and attempt counts.
* **Questions**: create *multiple choice* (four options, answer A-D) and *true/false* questions with
  category (a new category can be typed), difficulty, answer and explanation. They are saved in
  `data/teacher-questions.txt` and are available in new quizzes immediately and after every restart.
  The page also lists all questions with their correct answers.
* **Student results**: every student's attempts with student ID and name, quiz, status
  (*In progress*, *Submitted*, *Auto-submitted (time expired)*), score, percentage and pass/fail.
  Filter by student. *View* shows each question with the student's answer, the correct answer, marks and explanation.

## How permissions work
Permissions are enforced in the **Java server**, not in the pages:
* Every address is registered in `AppHandler` with the role it needs (`PUBLIC`, `ANY_USER`, `STUDENT`, `TEACHER`).
  One check runs before any page code: not signed in gives a redirect (or 401 for forms), the wrong role gives **403**.
* The role comes from a server-side session (a random 256-bit token in an HttpOnly, SameSite=Strict cookie).
  Nothing a browser sends can change it. Extra parameters such as `role=teacher` are ignored.
* A quiz and its results belong to one student: another student's quiz or result is answered with 404.
* Every form carries a secret token, and the server checks the `Origin` and `Host` headers (protection against other web sites posting forms or reaching the app).
* Five wrong passwords lock that ID for 30 seconds. Pages send a Content-Security-Policy that forbids scripts.
* The `test/IntegrationTests.java` tests call the teacher addresses and forms directly with a student session and check that nothing happens.

## Security limits (please read)
This is a **local classroom project, not a production login system**. Be clear about what it does not do:
* The login is **not secure against anyone with access to the computer that runs the server.** The data
  files in `data/` and `questions.txt` are plain text (they contain every correct answer and all results).
  A student who can open those files, or restart the app with `--addTeacher`, can bypass the login completely.
  Run the app on the teacher's own computer, not on a shared lab machine where students have file access.
* The demo passwords are public (they are in this README). They are only a starting point.
* The server accepts connections **only from the same computer** (`localhost`) and uses plain HTTP. That is
  safe for one computer, but it means students on other computers cannot connect. Opening it to a network
  would send passwords unencrypted, so it was left out on purpose.
* Anyone can create a student account with any free ID, so a student could register another student's ID first.
  The teacher can switch sign-up off (`--allowRegistration=false`) and use the demo/own accounts, but there is
  no screen for the teacher to create student accounts in this version.
* Passwords cannot be reset by a teacher. Delete `data/users.txt` to start again with demo accounts (this also removes registered students).
* A quiz that is running when the server stops is lost (it is not saved until it is submitted or the time ends).

## Where data is saved (`data/` folder, created automatically)
    users.txt              accounts: role|id|name|password hash
    teacher-questions.txt  questions added by teachers (same format as questions.txt)
    attempts.txt           every finished attempt with the questions and the student's answers

There is no database server: plain text files keep the project free of external libraries
(Java has no built-in SQL database; SQLite or H2 would need a downloaded .jar file).
Back up the `data` folder to keep results.

## Folders
    src/            Java source code (all classes)
    web/            style.css (the only non-Java file; pages are generated by Java)
    questions.txt   36 built-in questions
    data/           saved accounts, teacher questions and results (created when the app runs)
    screenshots/    Screenshots of version 2 (v1-original/ holds the old ones)
    test/           Java tests
    report/         Project report of version 1 (DOCX and PDF; not updated for the login feature)
    TESTING.md      Test results

Main classes: `AppHandler` (routes + permissions), `Pages` (all HTML), `UserStore`, `SessionManager`,
`QuestionBank`, `AttemptStore`, `Quiz`, `QuizManager`, `Result`, `TimerManager`.

## Question file format
One question per line in `questions.txt` (or `data/teacher-questions.txt`), fields separated by `|`:

    MCQ|Category|Easy|Question|Option A|Option B|Option C|Option D|B|Explanation
    TF|Category|Hard|Statement|True|Explanation

A `|` or `\` inside text is written as `\|` or `\\`. Restart the application after editing the file by hand.

## Tests
Windows: double-click `test.bat` (or run it in Command Prompt). Linux / macOS: `sh test.sh`.
It runs `TestRunner` (logic, accounts, saving) and `IntegrationTests` (the running web application, including
the permission checks). Details are in TESTING.md.

## Marking
Easy 1 mark, Medium 2, Hard 3. No negative marking. Pass mark is 40%.
