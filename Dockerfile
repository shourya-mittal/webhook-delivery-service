# Stage 1: build the jar with Maven and the full JDK.
FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /build
# Copy pom.xml first, so Docker reuses the downloaded libraries until pom.xml changes.
COPY pom.xml .
RUN mvn -B -ntp dependency:go-offline
COPY src ./src
# Tests need a database, so they run in CI, not here.
RUN mvn -B -ntp package -DskipTests

# Stage 2: the final image has only a Java runtime and the jar, no source code or build tools.
FROM eclipse-temurin:25-jre-alpine
WORKDIR /app
RUN addgroup -S app && adduser -S app -G app
COPY --from=build /build/target/webhook-delivery-service-*.jar app.jar
USER app
EXPOSE 8080
HEALTHCHECK --interval=5s --timeout=5s --start-period=60s --retries=5 \
  CMD wget -q -O /dev/null http://127.0.0.1:8080/actuator/health/readiness || exit 1
# This form (no shell) makes Java receive the stop signal, so the worker can finish its batch.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
