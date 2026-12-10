# syntax=docker/dockerfile:1
FROM eclipse-temurin:21-jdk-jammy AS development
WORKDIR /opt/maven-wrapper
COPY .mvn/ .mvn/
COPY mvnw ./
COPY docker/dev.sh /usr/local/bin/peoplebase-dev
RUN sed -i 's/\r$//' mvnw /usr/local/bin/peoplebase-dev \
    && chmod +x mvnw /usr/local/bin/peoplebase-dev
WORKDIR /workspace/backend
ENV SPRING_DOCKER_COMPOSE_ENABLED=false
EXPOSE 8080 5005
ENTRYPOINT ["peoplebase-dev"]

FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /build
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
# Windows checkouts may contain CRLF and need not preserve executable bits.
RUN sed -i 's/\r$//' mvnw && chmod +x mvnw
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -ntp dependency:go-offline
COPY src/main/ src/main/
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -ntp -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jre-jammy AS production
RUN apt-get update && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system peoplebase && useradd --system --gid peoplebase peoplebase
WORKDIR /app
COPY --from=build --chown=peoplebase:peoplebase /build/target/peoplebase-api-0.0.1-SNAPSHOT.jar app.jar
USER peoplebase
EXPOSE 8080
ENV SPRING_DOCKER_COMPOSE_ENABLED=false
HEALTHCHECK --interval=10s --timeout=5s --start-period=90s --retries=6 \
    CMD curl --fail --silent http://127.0.0.1:8080/actuator/health > /dev/null || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
