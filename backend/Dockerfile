# Build
FROM maven:3.10.0-eclipse-temurin-27 AS build
WORKDIR /src
# Maven Central answers 429 when it is busy: retry with a pause instead of failing the build.
ENV MAVEN_OPTS="-Daether.connector.http.retryHandler.count=6 -Daether.connector.http.retryHandler.interval=10000 -Daether.connector.http.retryHandler.serviceUnavailable=429,503"
COPY pom.xml .
# Download everything the build needs in a layer that changes only with pom.xml (cached in CI).
# dependency:go-offline misses some of it, so also package an empty stub project.
RUN mvn -B -q dependency:go-offline \
 && mkdir -p src/main/java/stub \
 && echo 'package stub; class Stub {}' > src/main/java/stub/Stub.java \
 && mvn -B -q package -DskipTests -Dspring-boot.repackage.skip=true \
 && rm -rf src target
COPY src src
# Offline: every dependency is already in the layer above, so no download can fail here.
RUN mvn -B -q -o package -DskipTests

# Run: small JRE image, non-root user
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S app && adduser -S -G app app
WORKDIR /app
COPY --from=build /src/target/trzosik.jar app.jar
USER app
# Keep memory small: the server is shared and has little RAM.
ENV JAVA_TOOL_OPTIONS="-Xms64m -Xmx256m -XX:MaxMetaspaceSize=128m -XX:ReservedCodeCacheSize=48m -Xss512k -XX:+UseSerialGC -XX:TieredStopAtLevel=1"
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=5s --start-period=90s --retries=3 \
  CMD wget -qO- http://127.0.0.1:8081/actuator/health/readiness >/dev/null || exit 1
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
