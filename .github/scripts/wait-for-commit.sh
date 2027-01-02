#!/usr/bin/env bash
# Waits until the application at URL is healthy and runs COMMIT: wait-for-commit.sh URL COMMIT [TIMEOUT_SECONDS]
set -euo pipefail

url="${1%/}"
commit="$2"
deadline=$((SECONDS + ${3:-120}))

while ((SECONDS < deadline)); do
  if curl -fs --max-time 10 "$url/actuator/health" | jq -e '.status == "UP"' > /dev/null 2>&1 &&
    curl -fs --max-time 10 "$url/actuator/info" | jq -e --arg commit "$commit" '.app.commit == $commit' > /dev/null 2>&1; then
    echo "$url is healthy and runs $commit"
    exit 0
  fi
  sleep 3
done

echo "::error::$url did not become healthy with commit $commit in time"
exit 1
