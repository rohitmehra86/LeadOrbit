# Runtime image — uses prebuilt fat JAR (no Maven in the image).
# Cursor publish and some build networks cannot reach Maven Central
# (UnresolvableModelException on spring-boot-starter-parent).
# Rebuild the JAR before deploy: ./scripts/refresh-deploy-jar.sh
FROM eclipse-temurin:21-jre-jammy
WORKDIR /app
RUN useradd -r -u 10001 appuser
COPY deploy/leadorbit.jar /app/app.jar
USER appuser
ENV PORT=8080
ENV SPRING_PROFILES_ACTIVE=supabase
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=65.0 -XX:+UseContainerSupport -Xms64m"
EXPOSE 8080
ENTRYPOINT ["sh","-c","exec java $JAVA_TOOL_OPTIONS -jar /app/app.jar --server.port=${PORT:-8080}"]
