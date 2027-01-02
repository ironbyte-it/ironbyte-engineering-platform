FROM maven:3.10.2-eclipse-temurin-27 AS build
WORKDIR /workspace

COPY pom.xml .
COPY src ./src

RUN mvn -B package -DskipTests

FROM eclipse-temurin:25-jre-alpine

RUN apk upgrade --no-cache \
    && addgroup -S ironbyte && adduser -S -G ironbyte ironbyte

WORKDIR /app

COPY --from=build /workspace/target/auth-service-*.jar /app/app.jar

USER ironbyte

EXPOSE 8081

HEALTHCHECK --interval=10s --timeout=5s --retries=5 \
  CMD wget -qO- http://localhost:8081/health/live >/dev/null 2>&1 || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]