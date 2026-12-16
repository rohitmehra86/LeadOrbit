#!/bin/sh
set -eu

# Spring listens privately; Next owns the public PORT and proxies API/health.
# Combined Free image: one Spring + one Next only (never `next start` with standalone).
SPRING_PORT="${SPRING_PORT:-8081}"
PUBLIC_PORT="${PORT:-8080}"

export API_PROXY_TARGET="${API_PROXY_TARGET:-http://127.0.0.1:${SPRING_PORT}}"
export NEXT_PUBLIC_API_BASE_URL="${NEXT_PUBLIC_API_BASE_URL:-/api-proxy}"
export SPRING_PROFILES_ACTIVE="${SPRING_PROFILES_ACTIVE:-supabase}"
export NODE_OPTIONS="${NODE_OPTIONS:---max-old-space-size=160}"
# Default Free-tier: skip in-process FFmpeg (set true only on larger hosts / workers).
export AI_VIDEO_COMPOSE_ENABLED="${AI_VIDEO_COMPOSE_ENABLED:-false}"

echo "JAVA_TOOL_OPTIONS=${JAVA_TOOL_OPTIONS:-(unset)}"
echo "NODE_OPTIONS=${NODE_OPTIONS}"
echo "AI_VIDEO_COMPOSE_ENABLED=${AI_VIDEO_COMPOSE_ENABLED}"
echo "Starting Spring Boot on ${SPRING_PORT}"
# shellcheck disable=SC2086
java ${JAVA_TOOL_OPTIONS} -jar /app/app.jar --server.port="${SPRING_PORT}" &
SPRING_PID=$!

i=0
while [ "$i" -lt 90 ]; do
  if curl -fsS "http://127.0.0.1:${SPRING_PORT}/livez" >/dev/null 2>&1; then
    echo "Spring is live"
    break
  fi
  i=$((i + 1))
  sleep 1
done

# Warm Hikari → Supabase so the first browser login is not a 15–20s cold connect.
j=0
while [ "$j" -lt 30 ]; do
  if curl -fsS "http://127.0.0.1:${SPRING_PORT}/readyz" >/dev/null 2>&1; then
    echo "Database pool warmed"
    break
  fi
  j=$((j + 1))
  sleep 1
done

echo "Starting Next.js on ${PUBLIC_PORT} (API proxy → ${API_PROXY_TARGET})"
cd /app/frontend
HOSTNAME=0.0.0.0 PORT="${PUBLIC_PORT}" node server.js &
NEXT_PID=$!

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
