#!/bin/sh
set -eu
# Future dedicated Background Worker entrypoint: Spring + FFmpeg only (no Next.js).
# Do not use on Free web — requires a paid Render worker plan.
export SPRING_PROFILES_ACTIVE="${SPRING_PROFILES_ACTIVE:-supabase}"
export AI_VIDEO_COMPOSE_ENABLED="${AI_VIDEO_COMPOSE_ENABLED:-true}"
export AI_COMPOSE_CONCURRENCY="${AI_COMPOSE_CONCURRENCY:-1}"
echo "Starting Spring compose worker (no Next.js)"
echo "JAVA_TOOL_OPTIONS=${JAVA_TOOL_OPTIONS:-(unset)}"
# shellcheck disable=SC2086
exec java ${JAVA_TOOL_OPTIONS} -jar /app/app.jar --server.port="${SPRING_PORT:-8081}"
