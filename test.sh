#!/bin/sh
# Compiles and runs all tests (JDK 17 or later needed). Takes about 30 seconds.
cd "$(dirname "$0")" || exit 1
mkdir -p out-test
javac -encoding UTF-8 -d out-test src/*.java test/*.java || exit 1
java -cp out-test TestRunner && java -cp out-test IntegrationTests
