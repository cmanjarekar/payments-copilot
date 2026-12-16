FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
RUN mvn -q dependency:go-offline
COPY src src
RUN mvn -q package -DskipTests

FROM eclipse-temurin:21-jre
RUN useradd --system --create-home app && mkdir /models && chown app /models
USER app
WORKDIR /app
COPY --from=build /build/target/payments-copilot-*.jar app.jar
# Embedding needs native memory next to the heap
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=50" MODEL_CACHE=/models DJL_CACHE_DIR=/models/djl LOGS_DIR=/logs
EXPOSE 8091
ENTRYPOINT ["java", "-jar", "app.jar"]
