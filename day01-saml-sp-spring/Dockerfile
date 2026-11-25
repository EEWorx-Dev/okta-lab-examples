# Multi-stage: compile with Maven, run on a JRE. Build context = this folder.
FROM maven:3.9-eclipse-temurin-21 AS compile
WORKDIR /src
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B -DskipTests package && cp target/*-SNAPSHOT.jar /app.jar

FROM eclipse-temurin:21-jre
USER root
RUN apt-get update && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*
COPY --from=compile /app.jar /app/app.jar
USER 1000
EXPOSE 8084
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
