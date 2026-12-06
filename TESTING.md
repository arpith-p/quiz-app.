# Testing

Date: 06 December 2026  
Environment: Linux, openjdk version "21.0.13.1" 2026-11-17, Chromium (Playwright)  
Not tested: Windows or macOS (including `run.bat`), Firefox, Safari, real phones.

## How to run

Java tests: compile and run `test/TestRunner.java` (commands are in README.md).  
Browser tests: `python test/BrowserTests.py` (needs Python and Playwright, takes about 4 minutes).

## Required scenarios

| # | Scenario | Test |
|---|---|---|
| 1 | Starting a quiz | T01 |
| 2 | Questions load | T02 |
| 3 | Selecting answers | T03 |
| 4 | Next and Previous | T04 |
| 5 | Countdown decreases | T05 |
| 6 | Timer not reset by navigation | T06, T07 |
| 7 | Automatic submission | T17-T20 |
| 8 | Manual submission | T08 |
| 9 | Scoring accuracy | T09, T13 |
| 10 | Unanswered questions | T10 |
| 11 | Result display | T11 |
| 12 | Restart | T12 |
| 13 | Invalid inputs | T15, T16 |

## Browser tests (22 of 22 passed)

| ID | Scenario | Observed | Status |
|---|---|---|---|
| T01 | Starting a quiz | Instructions showed 10 questions, 5 min, 40% pass mark; quiz opened | Pass |
| T02 | Loading questions | 10 unique questions loaded; running-quiz response held no correct answers | Pass |
| T03 | Selecting, changing and clearing an answer | Saved, changed and cleared correctly; counters updated | Pass |
| T04 | Next and Previous navigation | Position updated, selection retained, end buttons disabled | Pass |
| T05 | Countdown decreases | Display fell 5 s in 5.0 s of real time | Pass |
| T06 | Timer is not reset by navigation | Server time fell steadily from 293280 ms to 290110 ms | Pass |
| T07 | Page refresh during a quiz | Resumed same quiz; 291 s before refresh, 290 s after | Pass |
| T08 | Manual submission with confirmation | Dialog reported 7 answered, 3 unanswered; Cancel and Confirm both behaved correctly | Pass |
| T09 | Scoring accuracy | 6/17 marks = 35.29% (FAIL), matching expected 35.29% | Pass |
| T10 | Unanswered questions | 3 questions listed as Unanswered with 'Not answered' | Pass |
| T11 | Result page | Total 10, correct 4, incorrect 3, unanswered 3; review listed all 10; result survived refresh | Pass |
| T12 | Restarting the quiz | New quiz id, timer back at 05:00, 0 answered | Pass |
| T13 | All correct and nothing answered | All correct: 100% PASS. Blank paper: 0% FAIL, 5 unanswered | Pass |
| T14 | Category and difficulty filters | 3 Java Basics / Hard questions, 1 min 30 sec, with an explanatory note | Pass |
| T15 | Invalid input to the server | All 13 invalid requests rejected with the expected status; server stayed up | Pass |
| T16 | Server unreachable and expired session | Failed save was reported and rolled back; unknown quiz returned the user to Home | Pass |
| T17 | Automatic submission after a full real countdown (150 s) | Warning at 00:38, critical at 00:10, auto-submitted after 150.0 s; 2 correct, 1 incorrect, 2 unanswered; late answer got HTTP 409; remaining time 0 | Pass |
| T18 | Time expires while the confirmation box is open | Dialog closed itself and the auto-submitted result was shown (2 s per question server) | Pass |
| T19 | Time expires while the server cannot be reached | Timer held at 00:00 with all controls disabled; result loaded after reconnection | Pass |
| T20 | Browser closed before time expires | Quiz was marked auto-submitted with the one saved answer | Pass |
| T21 | Small screen layout (390 px wide) | Home, instructions, quiz and result all fitted within 390 px | Pass |
| T22 | Browser script errors | No uncaught errors | Pass |

## Java tests (25 of 25 passed)

1. Question bank loads all 36 questions
2. Bank has four categories with 9 questions each
3. Each category has 3 questions per difficulty
4. Shuffling options keeps the same correct answer
5. True or false options keep a fixed order
6. Question constructor rejects invalid data
7. Malformed question file is reported with its line number
8. Timer counts down with the clock
9. Timer never becomes negative
10. Starting the timer again does not reset it
11. Stopped timer stays frozen
12. All correct answers give 100 percent and a pass
13. Mixed answers are scored by marks
14. Nothing answered gives zero
15. Pass mark boundary: exactly 40 percent passes
16. Changing and clearing an answer
17. Invalid question or option number is rejected
18. Expired quiz is submitted automatically with saved answers
19. No answer is accepted after the time expires
20. Submitting twice returns the same result
21. Manager creates a quiz without repeated questions
22. Question order is randomised
23. Short pool gives a shorter quiz
24. Manager rejects invalid settings
25. Scheduler submits a real quiz after its time (5 seconds)
