# Render / Docker — builds the Spring Boot fat JAR from source.
# Uses Google's Maven Central mirror to avoid HTTP 429 on shared builder IPs.
# For a prebuilt-JAR-only image (no Maven), see Dockerfile.prebuilt.
FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY .mvn/settings.xml /root/.m2/settings.xml
COPY pom.xml .
COPY src ./src
# Use bash: /bin/sh (dash) rejects `set -o pipefail` with exit 2 on Render.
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

FROM eclipse-temurin:21-jre-jammy
WORKDIR /app
RUN apt-get update \
  && apt-get install -y --no-install-recommends ffmpeg \
  && rm -rf /var/lib/apt/lists/* \
  && useradd -r -u 10001 appuser
COPY --from=build /app/target/leadorbit-0.1.0-SNAPSHOT.jar /app/app.jar
USER appuser
ENV PORT=8080
ENV SPRING_PROFILES_ACTIVE=supabase
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=65.0 -XX:+UseContainerSupport -Xms64m"
EXPOSE 8080
ENTRYPOINT ["sh","-c","exec java $JAVA_TOOL_OPTIONS -jar /app/app.jar --server.port=${PORT:-8080}"]
