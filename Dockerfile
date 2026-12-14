# Dashboard stage: the React app is built here and served by Spring Boot from classpath:/static (ADR-12).
FROM node:22-alpine AS ui
WORKDIR /ui
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

# Build stage: tests run in CI (`mvn verify`, `npm test`), so the image build skips them.
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -B -ntp dependency:go-offline
COPY src ./src
COPY --from=ui /ui/dist ./src/main/resources/static
RUN mvn -B -ntp -DskipTests package && cp target/usage-billing-engine-*.jar /app.jar

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 1001 billing
USER billing
COPY --from=build /app.jar /app/app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
