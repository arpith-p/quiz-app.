# Testing (version 2: login, roles, teacher area)

Date: 09 December 2026
Environment: Linux, openjdk 21.0.13.1, code compiled with `--release 17` (the project's minimum JDK) and
all compiler warnings on; Chromium (Playwright) for the manual browser check.
**Not tested: Windows (including `run.bat` and `test.bat`), macOS, Firefox, Safari, real phones.**

## How to run
`test.bat` (Windows) or `sh test.sh`. It compiles everything and runs both test programs below.

## 1. TestRunner: 42 of 42 passed
The 25 tests of version 1 (question bank, timer, scoring, automatic submission, manager) pass unchanged in
behaviour, which shows the quiz logic was preserved. 17 new tests cover: the file format, salted password hashes
(not stored in plain text), demo accounts, a student account cannot sign in as teacher, registration rules,
accounts and teacher questions surviving a restart, session tokens, the 5-failure lock, quiz ownership, one
running quiz per student, and saving and reloading attempts (including auto-submitted ones and a half-written file).

## 2. IntegrationTests: 32 of 32 passed
These start the real server and send real HTTP requests. Highlights:

| Check | Result |
|---|---|
| Not signed in: every student/teacher address redirects to login; POSTs get 401 | Pass |
| Wrong password, unknown ID and wrong role give the same message and no cookie | Pass |
| Student gets 403 on all teacher pages | Pass |
| Student posts the teacher "create question" forms directly: 403, nothing saved, no file written | Pass |
| `role=teacher` and similar extra parameters, forged or guessed cookies: no extra rights | Pass |
| Teacher form without the form token, or with a foreign Origin header: 403 | Pass |
| Foreign Host header (DNS rebinding): 400 | Pass |
| Teacher gets 403 on student pages and cannot start a quiz | Pass |
| Teacher creates MCQ and True/False questions; invalid input is rejected and saves nothing | Pass |
| Student takes a quiz on the new category; no explanation shown during the quiz | Pass |
| Another student cannot open, answer, submit or view a quiz or result of someone else (404) | Pass |
| Teacher sees In progress, then Submitted, with student, answers, correct answers, score | Pass |
| Expired quiz is auto-submitted, status "Auto-submitted (time expired)" visible to student and teacher | Pass |
| Self-registration only creates students; duplicate/weak input rejected; names are HTML-escaped | Pass |
| Password change signs out other browsers; weak or published passwords refused | Pass |
| Logout ends the session on the server; 5 wrong passwords lock the ID | Pass |
| Only `style.css` is served (no `.js`, data or source files); CSP forbids scripts; no script code in any of the 50+ pages checked | Pass |
| After a restart: accounts, teacher questions and all results are still there | Pass |

## 3. Manual browser check (Chromium)
Signed in as student and teacher and went through every page. Checked: the countdown ticks on a page with no
script (60, 58, 55 seconds three seconds apart, correct minutes/seconds split); answers are saved on click;
the quiz was auto-submitted at zero and the browser moved to the result page by itself; a student opening
`/teacher/questions` got "Access denied" (403). This check found one real bug (the Referrer-Policy header made
the browser send `Origin: null`, which the cross-site check rejected, so login failed in a real browser). It is fixed
and the integration test now asserts the header. Screenshots are in `screenshots/`.

## Known gaps
* Version 1's Python browser tests were removed (no other language is allowed); the Java tests above replace them.
* The browser check was done by hand and is not repeatable by script.
* The project report in `report/` and the screenshots in `screenshots/v1-original/` describe version 1.
