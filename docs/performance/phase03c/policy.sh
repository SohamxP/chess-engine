#!/bin/bash
set -eu
t=target/validation
d=docs/performance/phase03c
for run in off1 on1 gate1 on2 gate2 off2 gate3 off3 on3; do
  java -cp "$t/${run%?}:target/classes:target/test-classes:$t" Policy docs/performance/phase03a/corpus.tsv > "$d/$run.csv"
  wc -l "$d/$run.csv"
done
