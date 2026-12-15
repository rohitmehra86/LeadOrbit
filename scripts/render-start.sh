#!/bin/sh
set -eu

# Spring listens privately; Next owns the public PORT and proxies API/health.
# Start Next immediately so Render sees an open PORT (avoids multi-minute 503
# while Spring Boot warms Hikari/Supabase — previously Next waited on /livez).
SPRING_PORT="${SPRING_PORT:-8081}"
PUBLIC_PORT="${PORT:-8080}"

export API_PROXY_TARGET="${API_PROXY_TARGET:-http://127.0.0.1:${SPRING_PORT}}"
export NEXT_PUBLIC_API_BASE_URL="${NEXT_PUBLIC_API_BASE_URL:-/api-proxy}"
export SPRING_PROFILES_ACTIVE="${SPRING_PROFILES_ACTIVE:-supabase}"

echo "Starting Spring Boot on ${SPRING_PORT}"
java $JAVA_TOOL_OPTIONS -jar /app/app.jar --server.port="${SPRING_PORT}" &
SPRING_PID=$!

echo "Starting Next.js on ${PUBLIC_PORT} (API proxy → ${API_PROXY_TARGET})"
cd /app/frontend
HOSTNAME=0.0.0.0 PORT="${PUBLIC_PORT}" node server.js &
NEXT_PID=$!

# Warm / log Spring readiness without blocking the public port.
(
  i=0
  while [ "$i" -lt 120 ]; do
    if ! kill -0 "$SPRING_PID" 2>/dev/null; then
      echo "Spring process exited before becoming live" >&2
      exit 0
    fi
    if curl -fsS "http://127.0.0.1:${SPRING_PORT}/livez" >/dev/null 2>&1; then
      echo "Spring is live"
      j=0
      while [ "$j" -lt 30 ]; do
        if curl -fsS "http://127.0.0.1:${SPRING_PORT}/readyz" >/dev/null 2>&1; then
          echo "Database pool warmed"
          exit 0
        fi
        j=$((j + 1))
        sleep 1
      done
      echo "Spring live but readyz not ready within wait window"
      exit 0
    fi
    i=$((i + 1))
    sleep 1
  done
  echo "Spring did not become live within wait window" >&2
) &

term() {
  kill "$NEXT_PID" "$SPRING_PID" 2>/dev/null || true
}
trap term INT TERM

while kill -0 "$SPRING_PID" 2>/dev/null && kill -0 "$NEXT_PID" 2>/dev/null; do
  sleep 2
done
term
wait || true
exit 1
