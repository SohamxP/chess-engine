#!/bin/bash
# Run from the project root. Arguments: output prefix, classpath, revision label.
set -euC
export GITHUB_SHA="$3"
java -cp "$2" com.chessengine.benchmark.EngineBenchmark --depth=2 --warmup=3 --runs=15 > "$1-depth2.csv"
java -cp "$2" com.chessengine.benchmark.EngineBenchmark --depth=3 --warmup=5 --runs=15 > "$1-depth3.csv"
