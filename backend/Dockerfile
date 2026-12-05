# syntax=docker/dockerfile:1
FROM gradle:8.14-jdk21 AS build
WORKDIR /src
COPY settings.gradle.kts build.gradle.kts ./
COPY shared/build.gradle.kts shared/
COPY api/build.gradle.kts api/
COPY timeline-service/build.gradle.kts timeline-service/
RUN --mount=type=cache,target=/home/gradle/.gradle gradle dependencies --no-daemon -q > /dev/null
COPY shared/src shared/src
COPY api/src api/src
RUN --mount=type=cache,target=/home/gradle/.gradle gradle :api:bootJar --no-daemon -x test \
    && cp api/build/libs/pulse-api-*.jar /app.jar

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S pulse && adduser -S pulse -G pulse
USER pulse
WORKDIR /app
COPY --from=build /app.jar app.jar
EXPOSE 8080
# Sized for a small shared VPS; override with JAVA_OPTS.
# JSON logs by default in the image; docker-compose.yml (dev) overrides this for plain logs.
ENV SPRING_PROFILES_ACTIVE=prod
ENV JAVA_OPTS="-XX:MaxRAMPercentage=60 -XX:+UseSerialGC"
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar app.jar"]
