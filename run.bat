@echo off
rem Compiles and starts the Quiz App (JDK 17 or later needed).
rem Example with another port:  run.bat --port=8081
cd /d "%~dp0"
if not exist out mkdir out
javac -encoding UTF-8 -d out src\*.java
if errorlevel 1 (pause & exit /b 1)
java -cp out QuizApplication %*
pause
