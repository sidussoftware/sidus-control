# Build context: the repository root  →  docker build -f backend/Dockerfile .
# The React app is built first and served by Spring Boot as static files.
# Its result and the jar are the same for amd64 and arm64: only the last stage is built for each of them.
FROM --platform=$BUILDPLATFORM node:26-alpine AS frontend
WORKDIR /src/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
# For the version: the pages link to the guide of the same one.
COPY backend/pom.xml /src/backend/
RUN npm run build

# Maven is already in the image: ./mvnw would download it at each build, and Maven Central often refuses that (HTTP 429).
FROM --platform=$BUILDPLATFORM maven:3-eclipse-temurin-25 AS build
WORKDIR /src
COPY backend/.mvn .mvn
COPY backend/pom.xml ./
RUN mvn -B -q dependency:go-offline
COPY backend/src src
COPY --from=frontend /src/frontend/dist src/main/resources/static
# Tests and format check already ran in CI (./mvnw verify)
RUN mvn -B -q package -DskipTests

FROM eclipse-temurin:25-jre
# curl: used by the compose healthcheck; openssh-client: to read the servers.
# useradd, not just a number after USER: ssh refuses to run for a user that is not in /etc/passwd.
RUN apt-get update && apt-get install -y --no-install-recommends curl openssh-client && rm -rf /var/lib/apt/lists/* \
 && useradd --system --uid 10001 app && mkdir -p /data/ssh && chown app /data/ssh
USER app
WORKDIR /app
COPY --from=build /src/target/*.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
