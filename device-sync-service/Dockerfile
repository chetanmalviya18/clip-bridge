# syntax=docker/dockerfile:1
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
ENV MAVEN_OPTS="-Xmx512m"

COPY pom.xml .
RUN --mount=type=cache,target=/root/.m2 mvn -B dependency:go-offline

COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B package -DskipTests

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

RUN addgroup -S clipbridge && adduser -S clipbridge -G clipbridge
COPY --from=build --chown=clipbridge:clipbridge /app/target/*.jar app.jar
USER clipbridge

ENV JAVA_TOOL_OPTIONS="-Xmx256m"
EXPOSE 8081

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
