# Testing Documentation

Test date: 05 December 2026  
Environment: Linux, openjdk version "21.0.13.1" 2026-11-17, Chromium (Playwright)  
Not tested: Windows or macOS (including `run.bat` and `test.bat`), Firefox, Safari, physical phones.

## Required scenarios

| # | Scenario | Covered by |
|---|---|---|
| 1 | Starting a quiz | T01 |
| 2 | Questions load | T02 |
| 3 | Selecting answers | T03 |
| 4 | Next and Previous | T04 |
| 5 | Countdown decreases | T05 |
| 6 | Timer not reset by navigation | T06, T07 |
| 7 | Automatic submission | T17, T18, T19, T20 |
| 8 | Manual submission | T08 |
| 9 | Scoring accuracy | T09, T13 |
| 10 | Unanswered questions | T10 |
| 11 | Result display | T11 |
| 12 | Restart | T12 |
| 13 | Invalid inputs | T15, T16 |

## Browser tests (22 of 22 passed)

| ID | Scenario | Expected | Observed | Status |
|---|---|---|---|---|
| T01 | Starting a quiz | Home page, instructions and quiz open in order | Instructions showed 10 questions, 5 min, 40% pass mark; quiz opened | Pass |
| T02 | Loading questions | 10 different questions, each with 2 or 4 options; no answers sent to browser | 10 unique questions loaded; running-quiz response held no correct answers | Pass |
| T03 | Selecting, changing and clearing an answer | Selection is saved on the server and shown in the palette | Saved, changed and cleared correctly; counters updated | Pass |
| T04 | Next and Previous navigation | Moves one question at a time and keeps selections | Position updated, selection retained, end buttons disabled | Pass |
| T05 | Countdown decreases | Displayed time falls by 1 second per second | Display fell 5 s in 5.0 s of real time | Pass |
| T06 | Timer is not reset by navigation | Remaining time keeps falling while moving between questions | Server time fell steadily from 293456 ms to 290294 ms | Pass |
| T07 | Page refresh during a quiz | Same quiz resumes with answers and without extra time | Resumed same quiz; 291 s before refresh, 291 s after | Pass |
| T08 | Manual submission with confirmation | Cancel keeps the quiz running; Confirm shows the result | Dialog reported 7 answered, 3 unanswered; Cancel and Confirm both behaved correctly | Pass |
| T09 | Scoring accuracy | Marks and percentage match an independent calculation | 7/21 marks = 33.33% (FAIL), matching expected 33.33% | Pass |
| T10 | Unanswered questions | Counted separately and given zero marks | 3 questions listed as Unanswered with 'Not answered' | Pass |
| T11 | Result page | Totals, status and answer review are displayed | Total 10, correct 4, incorrect 3, unanswered 3; review listed all 10; result survived refresh | Pass |
| T12 | Restarting the quiz | A new quiz starts with a full timer and no answers | New quiz id, timer back at 05:00, 0 answered | Pass |
| T13 | All correct and nothing answered | 100% PASS and 0% FAIL | All correct: 100% PASS. Blank paper: 0% FAIL, 5 unanswered | Pass |
| T14 | Category and difficulty filters | Only matching questions; short selections are explained | 3 Java Basics / Hard questions, 1 min 30 sec, with an explanatory note | Pass |
| T15 | Invalid input to the server | Clear 4xx error, no crash | All 13 invalid requests rejected with the expected status; server stayed up | Pass |
| T16 | Server unreachable and expired session | User sees a message; unsaved answer is not shown as saved | Failed save was reported and rolled back; unknown quiz returned the user to Home | Pass |
| T17 | Automatic submission after a full real countdown (150 s) | Warnings appear, quiz submits itself at 00:00, late answers refused | Warning at 00:38, critical at 00:10, auto-submitted after 150.2 s; 2 correct, 1 incorrect, 2 unanswered; late answer got HTTP 409; remaining time 0 | Pass |
| T18 | Time expires while the confirmation box is open | Box closes and the quiz is auto-submitted | Dialog closed itself and the auto-submitted result was shown (2 s per question server) | Pass |
| T19 | Time expires while the server cannot be reached | Answers stay locked; result appears after reconnection | Timer held at 00:00 with all controls disabled; result loaded after reconnection | Pass |
| T20 | Browser closed before time expires | Java server submits the quiz on its own | Quiz was marked auto-submitted with the one saved answer | Pass |
| T21 | Small screen layout (390 px wide) | No horizontal scrolling on any page | Home, instructions, quiz and result all fitted within 390 px | Pass |
| T22 | Browser script errors | No uncaught JavaScript errors during the run | No uncaught errors | Pass |

## Java tests (25 of 25 passed)

| # | Test | Status |
|---|---|---|
| 1 | Question bank loads all 36 questions | Pass |
| 2 | Bank has four categories with 9 questions each | Pass |
| 3 | Each category has 3 questions per difficulty | Pass |
| 4 | Shuffling options keeps the same correct answer | Pass |
| 5 | True or false options keep a fixed order | Pass |
| 6 | Question constructor rejects invalid data | Pass |
| 7 | Malformed question file is reported with its line number | Pass |
| 8 | Timer counts down with the clock | Pass |
| 9 | Timer never becomes negative | Pass |
| 10 | Starting the timer again does not reset it | Pass |
| 11 | Stopped timer stays frozen | Pass |
| 12 | All correct answers give 100 percent and a pass | Pass |
| 13 | Mixed answers are scored by marks | Pass |
| 14 | Nothing answered gives zero | Pass |
| 15 | Pass mark boundary: exactly 40 percent passes | Pass |
| 16 | Changing and clearing an answer | Pass |
| 17 | Invalid question or option number is rejected | Pass |
| 18 | Expired quiz is submitted automatically with saved answers | Pass |
| 19 | No answer is accepted after the time expires | Pass |
| 20 | Submitting twice returns the same result | Pass |
| 21 | Manager creates a quiz without repeated questions | Pass |
| 22 | Question order is randomised | Pass |
| 23 | Short pool gives a shorter quiz | Pass |
| 24 | Manager rejects invalid settings | Pass |
| 25 | Scheduler submits a real quiz after its time (5 seconds) | Pass |

## Changes made after testing

- The submission dialog sentence began with a number ("3 unanswered."). It was reworded after reviewing the screenshots, and the browser tests were run again.
