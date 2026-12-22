# Stage 1: Build Spring Boot JAR with JDK 21
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /app

COPY mvnw pom.xml ./
COPY .mvn .mvn
RUN chmod +x mvnw && ./mvnw dependency:go-offline -B

COPY src src
RUN ./mvnw package -DskipTests -B

# Stage 2: Minimal JRE 21 Runtime (Memory-optimized for Railway)
FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

COPY --from=build /app/target/*.jar app.jar

ENV BBATDAERI_SERVER_ADDRESS=0.0.0.0
ENV JAVA_TOOL_OPTIONS="-Xmx384m -XX:+UseSerialGC"
EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]
