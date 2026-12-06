#!/bin/sh
# Compiles and runs the Java tests.
cd "$(dirname "$0")" || exit 1
rm -rf out-test && mkdir out-test
javac -encoding UTF-8 -d out-test $(find src test -name '*.java') || exit 1
java -cp out-test quizapp.TestRunner
