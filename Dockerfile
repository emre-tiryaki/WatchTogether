FROM eclipse-temurin:21-jre
RUN useradd --system --no-create-home app
USER app
WORKDIR /app
COPY app/target/watchtogether.jar app.jar
ARG APP_COMMIT=local
ENV APP_COMMIT=$APP_COMMIT
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "app.jar"]
