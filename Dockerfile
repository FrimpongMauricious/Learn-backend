# syntax=docker/dockerfile:1

# ---- Build stage: compile with the Maven wrapper on JDK 21 ----
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src

# Dependencies first, so they stay cached until pom.xml changes.
COPY mvnw pom.xml ./
COPY .mvn .mvn
# Strip Windows line endings (if checked out on Windows) and make the wrapper executable.
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw && ./mvnw -q -B dependency:go-offline

COPY src src
# Tests run locally / in CI; the image build only packages.
RUN ./mvnw -q -B -DskipTests package && cp target/*.jar /src/app.jar

# ---- Run stage: slim JRE 21, non-root ----
FROM eclipse-temurin:21-jre
RUN groupadd --system app && useradd --system --gid app --no-create-home --shell /usr/sbin/nologin app
WORKDIR /app
COPY --from=build --chown=app:app /src/app.jar app.jar
USER app

# Render sets PORT; the app reads it via server.port=${PORT:8080}.
ENV PORT=8080
EXPOSE 8080

# Fit the heap to the container's memory limit and restart cleanly on OOM.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
