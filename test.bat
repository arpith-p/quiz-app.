@echo off
rem Compiles and runs the Java tests.
cd /d "%~dp0"
if exist out-test rmdir /s /q out-test
mkdir out-test
javac -encoding UTF-8 -d out-test src\quizapp\*.java src\quizapp\model\*.java src\quizapp\service\*.java src\quizapp\exception\*.java src\quizapp\web\*.java test\quizapp\*.java
if errorlevel 1 (pause & exit /b 1)
java -cp out-test quizapp.TestRunner
pause
