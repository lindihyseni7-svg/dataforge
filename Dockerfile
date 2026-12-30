FROM node:22-alpine AS web
WORKDIR /app/web
COPY web/package.json web/package-lock.json ./
RUN npm ci --ignore-scripts
COPY web .
RUN npx vite build --outDir /static

FROM maven:3-eclipse-temurin-21-alpine AS api
WORKDIR /app
COPY pom.xml .
RUN mvn -B -ntp -q dependency:go-offline
COPY src src
COPY --from=web /static src/main/resources/static
RUN mvn -B -ntp -q package -DskipTests

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=api /app/target/dataforge.jar .
RUN adduser -D app
USER app
EXPOSE 8080
# Fits into the 512 MB of a small server.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=60", "-XX:+UseSerialGC", "-jar", "dataforge.jar"]
