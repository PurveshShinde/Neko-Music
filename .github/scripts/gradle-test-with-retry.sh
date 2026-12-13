#!/usr/bin/env bash
set -euo pipefail

if [ "$#" -eq 0 ]; then
  echo "Usage: $0 <Gradle task> [<Gradle task> ...]" >&2
  exit 2
fi

gradle_options=(--no-daemon --no-parallel)
log_file="$RUNNER_TEMP/gradle-test.log"

for attempt in 1 2 3; do
  if ./gradlew "$@" "${gradle_options[@]}" 2>&1 | tee "$log_file"; then
    exit 0
  else
    gradle_status=${PIPESTATUS[0]}
  fi

  if ! grep -Fq 'Received status code 429 from server' "$log_file"; then
    exit "$gradle_status"
  fi

  if [ "$attempt" -eq 3 ]; then
    echo "Maven Central continued returning HTTP 429 after 3 attempts." >&2
    exit "$gradle_status"
  fi

  delay=$((attempt * 15))
  echo "Maven Central returned HTTP 429; retrying in ${delay}s (attempt $((attempt + 1))/3)."
  gradle_options+=(--refresh-dependencies)
  sleep "$delay"
done
