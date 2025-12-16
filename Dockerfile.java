FROM eclipse-temurin:17-jre-alpine

WORKDIR /app

# Copy the built jar file
COPY target/PersonalKnowledgeBaseAssistant-1.0.0.jar app.jar

# JVM options for container environment
ENV JAVA_OPTS="-Xmx4g -Xms2g -XX:+UseContainerSupport -XX:MaxRAMPercentage=75.0"

EXPOSE 8888

HEALTHCHECK --interval=30s --timeout=10s --start-period=60s --retries=3 \
  CMD wget --no-verbose --tries=1 --spider http://localhost:8888/api/system/health || exit 1

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
