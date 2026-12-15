#!/usr/bin/env bash
set -euo pipefail
cd "$(git rev-parse --show-toplevel)"
expected=8b7e4e531a37949852d515e626a7515ef51605c8
if [[ "$(git rev-parse HEAD)" != "$expected" ]]; then
  echo 'STOP: HEAD differs from the measured merge commit. Review before validating.' >&2; exit 1
fi
# Documentation changes are expected; tracked production changes are not.
if ! git diff --quiet HEAD -- . ':(exclude)docs/performance/**'; then
  echo 'STOP: tracked changes outside performance documentation.' >&2; exit 1
fi
if [[ ! -f web/package-lock.json ]] || [[ "$(shasum -a 256 web/package-lock.json | awk '{print $1}')" != '87e69f7ba44b5ed46558025bcfd66152952cf81c7fa3b63517045aea01b24dfc' ]]; then
  echo 'STOP: dependency lock differs from the measured browser baseline.' >&2; exit 1
fi
out="$PWD/docs/performance/phase05/validation/$(date -u +%Y%m%dT%H%M%SZ)"
mkdir -p "$out"
printf 'Commit: %s
' "$expected" | tee "$out/status.txt"
{ date -u; git status --short; java -version; mvn -version; node -v; npm -v; } > "$out/environment.txt" 2>&1
run() {
  local label="$1"; shift
  printf 'Running %s
' "$label" | tee -a "$out/status.txt"
  if "$@" 2>&1 | tee "$out/$label.log"; then
    printf 'PASS %s
' "$label" | tee -a "$out/status.txt"
  else
    printf 'FAIL %s
' "$label" | tee -a "$out/status.txt"
    echo "Evidence: $out"; exit 1
  fi
}
run java mvn --batch-mode clean verify
run search java -cp target/classes:target/test-classes com.chessengine.benchmark.EngineBenchmark --depth=2 --warmup=2 --runs=7
for row in '^position,strategy,depth,runs,' '^start,alpha-beta-tt-repeated,2,7,' '^start,alpha-beta-tt,2,7,' '^tactical,without-pruning,2,7,'; do
  if ! grep -q "$row" "$out/search.log"; then echo 'FAIL search output check' | tee -a "$out/status.txt"; exit 1; fi
done
run web-unit bash -c 'cd web && npm test'
run web-build bash -c 'cd web && npm run build'
run web-e2e bash -c 'cd web && npm run test:e2e'
echo 'PASS all local regression stages (Docker and deployment not run)' | tee -a "$out/status.txt"
echo "Evidence: $out"
