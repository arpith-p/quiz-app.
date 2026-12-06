#!/bin/sh
# Compiles and starts the Quiz App (JDK 17 or later needed).
# Example with another port:  sh run.sh --port=8081
cd "$(dirname "$0")" || exit 1
mkdir -p out
javac -encoding UTF-8 -d out src/*.java || exit 1
java -cp out QuizApplication "$@"
