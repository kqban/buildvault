FROM eclipse-temurin:21-jdk-noble AS build
WORKDIR /workspace
COPY . .
RUN sed -i 's/\r$//' ./gradlew && chmod +x ./gradlew && ./gradlew --no-daemon bootJar

FROM eclipse-temurin:21-jre-noble
WORKDIR /app
COPY --from=build /workspace/build/libs/game-build-tracker-1.0.0.jar /app/app.jar
EXPOSE 51847
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
