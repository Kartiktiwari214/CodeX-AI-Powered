FROM maven:3.9-eclipse-temurin-21 AS builder
WORKDIR /app

COPY codex-backend/pom.xml ./codex-backend/pom.xml
COPY codex-backend/src ./codex-backend/src
RUN mvn -B -f codex-backend/pom.xml clean package -DskipTests

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

COPY --from=builder /app/codex-backend/target/*.jar app.jar
COPY codex-backend/data ./data
RUN mkdir -p /app/data/explain-code-cache

ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=65.0 -XX:+UseSerialGC -Xss512k"
EXPOSE 8080

ENTRYPOINT ["sh", "-c", "exec java -Dserver.address=0.0.0.0 -Dserver.port=${PORT:-8080} -jar app.jar"]
