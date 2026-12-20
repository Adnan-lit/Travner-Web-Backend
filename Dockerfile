# ---- Build stage ----
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build

# Resolve dependencies in their own layer so source changes don't refetch them.
COPY pom.xml ./
RUN mvn -B -q dependency:go-offline

COPY src ./src
RUN mvn -B -q package -DskipTests && cp target/*.jar app.jar

# ---- Runtime stage ----
FROM eclipse-temurin:21-jre
WORKDIR /app
# Set before the training run below so the archive is recorded with the same JVM flags.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -Duser.timezone=UTC"

RUN groupadd --system app && useradd --system --gid app --no-create-home app
COPY --from=build /build/app.jar /tmp/app.jar

# Unpack the jar and record a class-data-sharing archive from a training run
# that exits as soon as the Spring context is up (before any runner touches
# MongoDB, so no secrets are needed at build time). Loading the archive cuts
# startup by about a third, which matters when Render wakes a sleeping service.
RUN java -Djarmode=tools -jar /tmp/app.jar extract --destination /app \
    && rm /tmp/app.jar \
    && SPRING_PROFILES_ACTIVE=prod MONGODB_URI=mongodb://127.0.0.1:1/cds \
       java -XX:ArchiveClassesAtExit=app.jsa -Dspring.context.exit=onRefresh -jar app.jar \
    && chown -R app:app /app
USER app

# Render injects PORT; application.yml binds server.port to it (default 8080).
EXPOSE 8080

# A stale or missing archive only logs a warning; the JVM starts without it.
ENTRYPOINT ["java", "-XX:SharedArchiveFile=app.jsa", "-jar", "app.jar"]
