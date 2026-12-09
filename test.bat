@echo off
rem Compiles and runs all tests (JDK 17 or later needed). Takes about 30 seconds.
cd /d "%~dp0"
if not exist out-test mkdir out-test
javac -encoding UTF-8 -d out-test src\*.java test\*.java
if errorlevel 1 (pause ^& exit /b 1)
java -cp out-test TestRunner
java -cp out-test IntegrationTests
pause
