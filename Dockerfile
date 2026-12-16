# Render (repo-root context): Spring Boot API + Next.js UI in one service.
# Public PORT serves Next; /api-proxy/* and /livez rewrite to local Spring.

FROM maven:3.9.9-eclipse-temurin-21 AS backend-build
WORKDIR /app
COPY backend/.mvn/settings.xml /root/.m2/settings.xml
COPY backend/pom.xml .
COPY backend/src ./src
# Use bash: /bin/sh (dash) rejects `set -o pipefail` with exit 2 on Render.
# Fail fast on compile errors; retry only transient dependency fetch failures.
RUN bash -euo pipefail -c '\
  ok=0; \
  for i in 1 2 3 4 5; do \
    if mvn -B -U -DskipTests package 2>&1 | tee /tmp/mvn.log; then ok=1; break; fi; \
    if grep -E "COMPILATION ERROR|cannot find symbol|package .+ does not exist" /tmp/mvn.log >/dev/null; then \
      echo "Maven compile failed — not retrying"; \
      exit 1; \
    fi; \
    echo "Maven attempt $i failed (likely dependency fetch); sleeping $((i * 20))s"; \
    sleep $((i * 20)); \
  done; \
  test "$ok" -eq 1; \
  test -f target/leadorbit-0.1.0-SNAPSHOT.jar'

FROM node:22-bookworm-slim AS frontend-build
WORKDIR /frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
# NEXT_PUBLIC_* must be present at `next build` (inlined into the client bundle).
# Render Docker: declare ARG so dashboard/env vars are available as build-args.
ARG NEXT_PUBLIC_API_BASE_URL=/api-proxy
ARG NEXT_PUBLIC_GOOGLE_MAPS_API_KEY=
ENV API_PROXY_TARGET=http://127.0.0.1:8081
ENV NEXT_PUBLIC_API_BASE_URL=$NEXT_PUBLIC_API_BASE_URL
ENV NEXT_PUBLIC_GOOGLE_MAPS_API_KEY=$NEXT_PUBLIC_GOOGLE_MAPS_API_KEY
RUN npm run build \
  && test -f .next/standalone/server.js

# Temurin already has Java 21. Install Node from official tarball (avoids apt
# openjdk-21 failures on node:*-slim / mirror flakes on Render builders).
FROM eclipse-temurin:21-jre-jammy
WORKDIR /app
ARG NODE_VERSION=22.14.0
RUN apt-get update \
  && apt-get install -y --no-install-recommends curl ca-certificates xz-utils ffmpeg \
  && curl -fsSL "https://nodejs.org/dist/v${NODE_VERSION}/node-v${NODE_VERSION}-linux-x64.tar.xz" \
    | tar -xJ -C /usr/local --strip-components=1 \
  && node -v && npm -v \
  && ffmpeg -version >/dev/null \
  && rm -rf /var/lib/apt/lists/* \
  && useradd -r -u 10001 appuser

COPY --from=backend-build /app/target/leadorbit-0.1.0-SNAPSHOT.jar /app/app.jar
COPY --from=frontend-build /frontend/.next/standalone /app/frontend
COPY --from=frontend-build /frontend/.next/static /app/frontend/.next/static
COPY --from=frontend-build /frontend/public /app/frontend/public
COPY scripts/render-start.sh /app/render-start.sh
COPY scripts/render-worker-start.sh /app/render-worker-start.sh
RUN chmod +x /app/render-start.sh /app/render-worker-start.sh && chown -R appuser:appuser /app

USER appuser
ENV PORT=8080
ENV SPRING_PORT=8081
ENV SPRING_PROFILES_ACTIVE=supabase
# Free combined Next+Spring+optional FFmpeg: keep JVM well under the 512 MB cgroup.
# render.yaml must match — Render env overrides this ENV if set differently.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=40.0 -XX:+UseContainerSupport -Xms32m -XX:MaxMetaspaceSize=96m -XX:ReservedCodeCacheSize=48m -XX:+ExitOnOutOfMemoryError"
ENV NODE_OPTIONS="--max-old-space-size=160"
ENV NEXT_PUBLIC_API_BASE_URL=/api-proxy
ENV API_PROXY_TARGET=http://127.0.0.1:8081
ENV AI_VIDEO_COMPOSE_ENABLED=false
ENV AI_COMPOSE_CONCURRENCY=1
ENV AI_VIDEO_MAX_RAW_MB=12
# Runtime copy is harmless; Maps key for the browser was already inlined at build.
EXPOSE 8080
ENTRYPOINT ["/app/render-start.sh"]
