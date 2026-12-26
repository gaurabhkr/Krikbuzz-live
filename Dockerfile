# syntax=docker/dockerfile:1
# Krikbuzz Live — single-image build for Render (Docker runtime, free tier: 512 MB).
# Build:  docker build -t krikbuzz-live .
# Run:    docker run -p 8080:8080 --env-file .env krikbuzz-live

# ---------- build stage ----------
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build

# Dependencies first (cached layer while only src/ changes).
COPY pom.xml .
RUN mvn -B -q dependency:go-offline || true

# Compile + package the executable jar (tests run in CI/local, not in the image build).
COPY src ./src
RUN mvn -B -q -Dmaven.test.skip=true package

# ---------- runtime stage ----------
FROM eclipse-temurin:21-jre
WORKDIR /app

# Run as an unprivileged user.
RUN useradd --system --uid 1001 appuser
COPY --from=build /build/target/krikbuzz-live-*.jar app.jar
USER appuser

# Render injects PORT; the app reads it via server.port=${PORT:8080}.
ENV PORT=8080
EXPOSE 8080

# Fits Render's 512 MB free instance: bounded heap + metaspace, serial GC.
ENV JAVA_OPTS="-Xmx320m -XX:MaxMetaspaceSize=128m -XX:+UseSerialGC"

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
