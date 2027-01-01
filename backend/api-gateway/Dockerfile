FROM eclipse-temurin:21-jre-alpine AS runner

WORKDIR /app

# Patch OS packages and create a non-root user for production security
RUN apk upgrade --no-cache \
    && addgroup --system --gid 1000 spring \
    && adduser --system --uid 1000 --ingroup spring spring

COPY target/api-gateway-0.0.1-SNAPSHOT.jar app.jar

USER spring:spring

EXPOSE 8080

HEALTHCHECK --interval=10s --timeout=5s --start-period=20s --retries=5 \
  CMD wget -qO- http://localhost:8080/health/live >/dev/null 2>&1 || exit 1

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
