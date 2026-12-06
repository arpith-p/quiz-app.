"use strict";

// User interface only. Questions, answers, timing and scoring are decided by the Java server.

const STORAGE_KEY = "quizId";
const $ = (id) => document.getElementById(id);

const state = {
  options: null,
  quizId: null,
  questions: [],
  answers: [],
  current: 0,
  duration: 0,
  deadline: 0,
  ticker: null,
  lastSync: 0,
  locked: false,
  syncing: false,
  saveQueue: Promise.resolve()
};

async function api(path, form) {
  const settings = form
    ? { method: "POST", body: new URLSearchParams(form) }
    : { method: "GET" };
  let response;
  try {
    response = await fetch(path, settings);
  } catch (e) {
    throw new Error("Cannot reach the server. Check that the Java application is running.");
  }
  const data = await response.json().catch(() => ({}));
  if (!response.ok) {
    const error = new Error(data.error || "The request failed.");
    error.status = response.status;
    throw error;
  }
  return data;
}

function showView(name) {
  for (const view of document.querySelectorAll(".view")) {
    view.hidden = view.id !== "view-" + name;
  }
  window.scrollTo(0, 0);
}

function showMessage(text) {
  $("message").textContent = text || "";
  $("message").hidden = !text;
}

function formatTime(millis) {
  const total = Math.max(0, Math.ceil(millis / 1000));
  const minutes = Math.floor(total / 60);
  const seconds = total % 60;
  return String(minutes).padStart(2, "0") + ":" + String(seconds).padStart(2, "0");
}

function describeDuration(seconds) {
  const m = Math.floor(seconds / 60);
  const s = seconds % 60;
  const parts = [];
  if (m) parts.push(m + " min");
  if (s || !m) parts.push(s + " sec");
  return parts.join(" ");
}

function element(tag, text, className) {
  const node = document.createElement(tag);
  if (text !== undefined) node.textContent = text;
  if (className) node.className = className;
  return node;
}

// ---------- instructions ----------

function fillSelect(select, values, labels) {
  select.replaceChildren(...values.map((value, i) => {
    const option = element("option", labels ? labels[i] : String(value));
    option.value = value;
    return option;
  }));
}

async function openInstructions() {
  showMessage("");
  try {
    if (!state.options) {
      const o = await api("/api/options");
      state.options = o;
      fillSelect($("category"), ["All", ...o.categories], ["All categories", ...o.categories]);
      fillSelect($("difficulty"), ["All", ...o.difficulties], ["Mixed (all levels)", ...o.difficulties]);
      fillSelect($("count"), o.counts);
      $("count").value = "10";
      $("info-pass").textContent = o.passPercentage + "%";
      $("info-rate").textContent = "You get " + o.secondsPerQuestion + " seconds for each question, as one common timer for the whole quiz.";
    }
    showView("instructions");
    await updatePreview();
  } catch (e) {
    showMessage(e.message);
  }
}

function selection() {
  return { category: $("category").value, difficulty: $("difficulty").value, count: $("count").value };
}

async function updatePreview() {
  $("btn-begin").disabled = true;
  try {
    const p = await api("/api/preview?" + new URLSearchParams(selection()));
    $("info-count").textContent = p.questionCount;
    $("info-time").textContent = describeDuration(p.durationSeconds);
    $("info-note").textContent = "Only " + p.questionCount + " questions match this selection, so the quiz will be shorter than requested.";
    $("info-note").hidden = p.questionCount >= p.requested;
    $("btn-begin").disabled = p.questionCount === 0;
    showMessage("");
  } catch (e) {
    showMessage(e.message);
  }
}

// ---------- quiz ----------

async function beginQuiz() {
  $("btn-begin").disabled = true;
  try {
    openQuiz(await api("/api/quiz/start", selection()));
  } catch (e) {
    showMessage(e.message);
  } finally {
    $("btn-begin").disabled = false;
  }
}

function openQuiz(data) {
  showMessage("");
  state.quizId = data.quizId;
  state.questions = data.questions;
  state.answers = data.answers;
  state.duration = data.durationMillis;
  state.current = 0;
  state.locked = false;
  state.syncing = false;
  state.saveQueue = Promise.resolve();
  remember(data.quizId);
  setControlsLocked(false);
  syncClock(data.remainingMillis);
  buildPalette();
  showQuestion(0);
  showView("quiz");
  clearInterval(state.ticker);
  state.ticker = setInterval(tick, 200);
  tick();
}

// The deadline is measured with performance.now(), so changing the system clock has no effect.
function syncClock(remainingMillis) {
  state.deadline = performance.now() + remainingMillis;
  state.lastSync = performance.now();
}

function remaining() {
  return Math.max(0, state.deadline - performance.now());
}

function tick() {
  const left = remaining();
  $("time").textContent = formatTime(left);
  const share = left / state.duration;
  const critical = left <= 10000;
  const warning = !critical && (share <= 0.25);
  $("timer").classList.toggle("critical", critical);
  $("timer").classList.toggle("warning", warning);
  $("time-warning").textContent = left === 0 ? "Time is up. Submitting your answers."
    : critical ? "Less than 10 seconds left." : "";
  if ($("confirm").open) {
    $("confirm-time").textContent = "Time remaining: " + formatTime(left);
  }
  if (left === 0) {
    handleExpiry();
  } else if (performance.now() - state.lastSync > 15000) {
    state.lastSync = performance.now();
    refreshFromServer();
  }
}

async function handleExpiry() {
  setControlsLocked(true);
  if ($("confirm").open) $("confirm").close();
  if (performance.now() - state.lastSync < 400) return;
  state.lastSync = performance.now();
  await refreshFromServer();
}

async function refreshFromServer() {
  if (state.syncing || !state.quizId) return;
  state.syncing = true;
  const id = state.quizId;
  try {
    const data = await api("/api/quiz/state?" + new URLSearchParams({ quizId: id }));
    if (id !== state.quizId) return;
    if (data.submitted) {
      showResult(data.result);
    } else {
      syncClock(data.remainingMillis);
      if (data.remainingMillis > 0 && state.locked) setControlsLocked(false);
    }
    showMessage("");
  } catch (e) {
    if (e.status === 404) abandonQuiz(e.message);
    else showMessage(e.message);
  } finally {
    state.syncing = false;
  }
}

function setControlsLocked(locked) {
  state.locked = locked;
  $("options-box").disabled = locked;
  $("btn-submit").disabled = locked;
  $("btn-clear").disabled = locked || state.answers[state.current] === -1;
  $("btn-prev").disabled = locked || state.current === 0;
  $("btn-next").disabled = locked || state.current === state.questions.length - 1;
  for (const button of $("palette").children) button.disabled = locked;
}

function buildPalette() {
  $("palette").replaceChildren(...state.questions.map((q, i) => {
    const button = element("button", String(i + 1));
    button.type = "button";
    button.addEventListener("click", () => showQuestion(i));
    return button;
  }));
}

function showQuestion(index) {
  if (index < 0 || index >= state.questions.length) return;
  state.current = index;
  const q = state.questions[index];
  $("meta").textContent = [q.category, q.difficulty, q.type, q.marks + (q.marks === 1 ? " mark" : " marks")].join("  |  ");
  $("question-text").textContent = q.text;
  $("options").replaceChildren(...q.options.map((text, i) => {
    const label = element("label", undefined, "option");
    const radio = document.createElement("input");
    radio.type = "radio";
    radio.name = "option";
    radio.value = i;
    radio.checked = state.answers[index] === i;
    radio.addEventListener("change", () => saveAnswer(index, i));
    label.append(radio, element("span", text));
    label.classList.toggle("selected", radio.checked);
    return label;
  }));
  refreshStatus();
}

function refreshStatus() {
  const total = state.questions.length;
  const answered = state.answers.filter((a) => a !== -1).length;
  $("position").textContent = "Question " + (state.current + 1) + " of " + total;
  $("answered-count").textContent = answered + " answered, " + (total - answered) + " unanswered";
  $("progress-fill").style.width = (answered / total * 100) + "%";
  [...$("palette").children].forEach((button, i) => {
    button.classList.toggle("answered", state.answers[i] !== -1);
    button.classList.toggle("current", i === state.current);
    button.setAttribute("aria-label", "Question " + (i + 1) + (state.answers[i] === -1 ? ", unanswered" : ", answered"));
  });
  [...$("options").children].forEach((label) => {
    label.classList.toggle("selected", label.firstChild.checked);
  });
  setControlsLocked(state.locked);
}

// Saves are sent one after another so that the server receives them in order.
function saveAnswer(index, option) {
  if (state.locked) return;
  const id = state.quizId;
  const previous = state.answers[index];
  state.answers[index] = option;
  refreshStatus();
  state.saveQueue = state.saveQueue.then(async () => {
    try {
      await api("/api/quiz/answer", { quizId: id, question: index, option: option });
      showMessage("");
    } catch (e) {
      if (id !== state.quizId) return;
      if (e.status === 409) {
        await refreshFromServer();
      } else if (e.status === 404) {
        abandonQuiz(e.message);
      } else {
        state.answers[index] = previous;
        showQuestion(state.current);
        showMessage("Your last answer was not saved. " + e.message);
      }
    }
  });
}

function clearAnswer() {
  saveAnswer(state.current, -1);
  showQuestion(state.current);
}

function askToSubmit() {
  const unanswered = state.answers.filter((a) => a === -1).length;
  const answered = state.answers.length - unanswered;
  $("confirm-text").textContent = "You have answered " + answered + " of " + state.answers.length + " questions"
    + (unanswered ? " (" + unanswered + " unanswered)" : "") + ". You cannot change answers after submitting.";
  $("confirm-time").textContent = "Time remaining: " + formatTime(remaining());
  $("confirm").showModal();
}

async function submitQuiz() {
  $("confirm").close();
  const id = state.quizId;
  setControlsLocked(true);
  try {
    await state.saveQueue;
    if (id !== state.quizId || !state.ticker) return;
    const data = await api("/api/quiz/submit", { quizId: id });
    showResult(data.result);
  } catch (e) {
    if (e.status === 404) {
      abandonQuiz(e.message);
    } else {
      setControlsLocked(false);
      showMessage("The quiz was not submitted. " + e.message);
    }
  }
}

function stopTimer() {
  clearInterval(state.ticker);
  state.ticker = null;
}

function abandonQuiz(reason) {
  stopTimer();
  forget();
  state.quizId = null;
  if ($("confirm").open) $("confirm").close();
  showView("home");
  showMessage(reason);
}

// ---------- result ----------

function showResult(r) {
  stopTimer();
  if ($("confirm").open) $("confirm").close();
  showMessage("");
  $("auto-banner").hidden = !r.autoSubmitted;
  $("percentage").textContent = r.percentage + "%";
  $("marks").textContent = "Final marks: " + r.marksObtained + " out of " + r.totalMarks + "  (pass mark " + r.passPercentage + "%)";
  $("verdict").textContent = r.passed ? "PASS" : "FAIL";
  $("verdict").className = "verdict " + (r.passed ? "pass" : "fail");
  $("r-total").textContent = r.totalQuestions;
  $("r-correct").textContent = r.correct;
  $("r-incorrect").textContent = r.incorrect;
  $("r-unanswered").textContent = r.unanswered;
  $("r-time").textContent = formatTime(r.timeTakenMillis);
  $("review").replaceChildren(...r.reviews.map((item) => {
    const li = document.createElement("li");
    const title = element("h3");
    const words = { CORRECT: "Correct", INCORRECT: "Incorrect", UNANSWERED: "Unanswered" };
    title.append(element("span", words[item.status], "tag " + item.status), document.createTextNode(item.text));
    li.append(title);
    li.append(element("p", "Your answer: " + (item.selected === -1 ? "Not answered" : item.options[item.selected])));
    li.append(element("p", "Correct answer: " + item.options[item.correctIndex]));
    li.append(element("p", item.explanation, "why"));
    return li;
  }));
  showView("result");
}

function restart() {
  forget();
  state.quizId = null;
  openInstructions();
}

// ---------- resume after refresh ----------

function remember(id) {
  try { sessionStorage.setItem(STORAGE_KEY, id); } catch (e) { /* storage unavailable */ }
}

function forget() {
  try { sessionStorage.removeItem(STORAGE_KEY); } catch (e) { /* storage unavailable */ }
}

async function resume() {
  let id = null;
  try { id = sessionStorage.getItem(STORAGE_KEY); } catch (e) { /* storage unavailable */ }
  if (!id) return;
  try {
    const data = await api("/api/quiz/state?" + new URLSearchParams({ quizId: id }));
    if (data.submitted) {
      state.quizId = id;
      showResult(data.result);
    } else {
      openQuiz(data);
    }
  } catch (e) {
    if (e.status === 404) forget();
    showMessage(e.message);
  }
}

$("btn-start").addEventListener("click", openInstructions);
$("btn-back").addEventListener("click", () => { showMessage(""); showView("home"); });
$("btn-begin").addEventListener("click", beginQuiz);
for (const id of ["category", "difficulty", "count"]) $(id).addEventListener("change", updatePreview);
$("btn-prev").addEventListener("click", () => showQuestion(state.current - 1));
$("btn-next").addEventListener("click", () => showQuestion(state.current + 1));
$("btn-clear").addEventListener("click", clearAnswer);
$("btn-submit").addEventListener("click", askToSubmit);
$("btn-cancel").addEventListener("click", () => $("confirm").close());
$("btn-confirm").addEventListener("click", submitQuiz);
$("btn-restart").addEventListener("click", restart);
// A hidden tab slows down timers, so check again as soon as it is visible.
document.addEventListener("visibilitychange", () => {
  if (!document.hidden && state.ticker) { tick(); refreshFromServer(); }
});

resume();
