# One image with the screens and the API. Build:  docker build -t e-invoicing .
# Tests do not run here; CI runs them (mvn verify, npm test) before this image is built.

# 1. The React screens
FROM node:22.24.0-alpine3.24 AS screens
WORKDIR /frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
RUN npm run build

# 2. The Spring Boot jar, with the screens inside as static files
FROM maven:3.10.3-eclipse-temurin-21 AS jar
WORKDIR /build
COPY pom.xml ./
# Downloaded in their own layer, so a code change does not download everything again.
RUN mvn --batch-mode --quiet dependency:go-offline
COPY src/main ./src/main
COPY --from=screens /frontend/dist ./src/main/resources/static
RUN mvn --batch-mode --quiet -Dmaven.test.skip=true package \
    && cp target/e-invoicing-platform-*.jar /build/app.jar

# 3. What runs: only a Java runtime and the jar
FROM eclipse-temurin:21.0.13.1_2-jre-alpine-3.24
RUN addgroup -S app && adduser -S -G app -H app
WORKDIR /app
COPY --from=jar /build/app.jar ./app.jar
USER app
# Server settings for running behind an HTTPS proxy (application-prod.yaml). The database and all secrets
# come from environment variables at start, never from the image.
ENV SPRING_PROFILES_ACTIVE=prod \
    PORT=8080
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD wget -q -O /dev/null "http://127.0.0.1:${PORT}/api/health" || exit 1
# Use at most 75 % of the container's memory for the Java heap; small cloud plans have 512 MB.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
