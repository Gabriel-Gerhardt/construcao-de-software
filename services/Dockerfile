# Imagem de qualquer serviço Java do PulsePass. Uso:
#   docker build -f services/Dockerfile --build-arg MODULO=inventory-service services
# Estágio 1: compila só o módulo pedido (e o platform-commons) com cache do repositório Maven.
FROM maven:3.9.9-eclipse-temurin-21 AS build
ARG MODULO
WORKDIR /src
COPY pom.xml checkstyle.xml ./
COPY platform-commons platform-commons
COPY payment-simulator payment-simulator
COPY inventory-service inventory-service
COPY checkout-service checkout-service
COPY ticket-service ticket-service
COPY iam-service iam-service
COPY telemetry-service telemetry-service
COPY realtime-service realtime-service
COPY api-gateway api-gateway
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -ntp -q -pl ${MODULO} -am package -DskipTests -Dspotless.check.skip=true -Dcheckstyle.skip=true \
 && cp ${MODULO}/target/${MODULO}-*.jar /app.jar

# Estágio 2: só o JRE, usuário sem privilégios.
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S app -G app && mkdir -p /dados && chown app:app /dados
USER app
WORKDIR /app
COPY --from=build /app.jar app.jar
EXPOSE 8080
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError"
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --retries=10 \
  CMD wget -qO- http://localhost:8080/actuator/health/readiness | grep -q UP || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
