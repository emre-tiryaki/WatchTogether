FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build
COPY pom.xml ./
COPY app/pom.xml app/
COPY ai-agent/pom.xml ai-agent/
COPY app/src/main app/src/main
# The pipeline has run the tests before it builds or deploys an image.
RUN mvn --batch-mode --no-transfer-progress --projects app package -Dmaven.test.skip=true

FROM eclipse-temurin:17-jre
RUN useradd --system --no-create-home app
USER app
WORKDIR /app
COPY --from=build /build/app/target/watchtogether.jar app.jar
ARG GIT_COMMIT=local
ENV GIT_COMMIT=$GIT_COMMIT
EXPOSE 8080
# For 512 MB of memory and a fraction of a CPU: the heap leaves room for the rest, and the start costs less work.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=45", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1", "-jar", "app.jar"]
