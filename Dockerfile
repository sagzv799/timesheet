# One image: Spring Boot serves the API and the built React app.
# Build context is the repo root (the backend build also builds ../frontend).

# ---- build ----
# Runs on the build machine's own architecture: the jar it produces runs anywhere, so there's no need
# to emulate the target (ARM in AWS) for the slow part.
FROM --platform=$BUILDPLATFORM eclipse-temurin:21-jdk-noble AS build
# The Node binary that Maven downloads to build the frontend needs libatomic.
RUN apt-get update \
    && apt-get install -y --no-install-recommends libatomic1 \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /src

# Download Maven and dependencies first so code changes don't redo it.
COPY backend/mvnw backend/pom.xml backend/
COPY backend/.mvn backend/.mvn
RUN cd backend && ./mvnw -B -q dependency:go-offline

COPY frontend frontend
COPY backend/src backend/src
# Tests run in CI (they need Docker for Testcontainers); the image build only packages.
RUN cd backend && ./mvnw -B -q package -DskipTests \
    && cp target/timesheet-*.jar /app.jar

# ---- runtime ----
# The target platform: linux/arm64 for AWS (Graviton), whatever the local machine is for Compose.
FROM eclipse-temurin:21-jre-noble
RUN groupadd --system app && useradd --system --gid app --home /app app
WORKDIR /app
COPY --from=build /app.jar app.jar
# Amazon's CA bundle, so the app can verify it's really talking to our RDS database (sslmode=verify-full).
ADD --chmod=444 https://truststore.pki.rds.amazonaws.com/global/global-bundle.pem /app/rds-ca.pem
USER app

EXPOSE 8080
# Size the heap from the container's memory limit (ECS task size), not the host's.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --retries=3 \
    CMD wget -qO- http://localhost:8080/actuator/health/liveness >/dev/null 2>&1 || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
