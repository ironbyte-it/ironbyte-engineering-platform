FROM eclipse-temurin:21-jre-alpine AS runner

WORKDIR /app

# Non-root user for production security
RUN addgroup --system --gid 1000 spring \
    && adduser --system --uid 1000 --ingroup spring spring

COPY target/api-gateway-0.0.1-SNAPSHOT.jar app.jar

USER spring:spring

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
