# syntax=docker/dockerfile:1
# Production pipelines should pin base images to immutable @sha256 digests (e.g., eclipse-temurin:21-jre-alpine@sha256:...).
FROM maven:3.10.2-eclipse-temurin-27 AS build
WORKDIR /src
COPY backend/pom.xml backend/pom.xml
COPY backend/bom-wire-contract/pom.xml backend/bom-wire-contract/pom.xml
COPY backend/bom-mars-core/pom.xml backend/bom-mars-core/pom.xml
COPY backend/bom-earth-correspondent/pom.xml backend/bom-earth-correspondent/pom.xml
RUN mvn -f backend/pom.xml -pl bom-earth-correspondent -am -B -ntp dependency:go-offline
COPY backend/bom-wire-contract backend/bom-wire-contract
COPY backend/bom-earth-correspondent backend/bom-earth-correspondent
RUN mvn -f backend/pom.xml -pl bom-earth-correspondent -am -B -ntp -DskipTests package

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S bom && adduser -S bom -G bom && apk add --no-cache curl
WORKDIR /app
COPY --from=build /src/backend/bom-earth-correspondent/target/bom-earth-correspondent-*.jar /app/app.jar
USER bom
EXPOSE 8081
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75.0 -XX:+UseG1GC"
HEALTHCHECK --interval=10s --timeout=3s --start-period=30s --retries=5 \
  CMD curl -fsS http://localhost:8081/actuator/health/liveness || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
