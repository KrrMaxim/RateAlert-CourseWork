FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
COPY src src
RUN mvn -B package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /build/target/ratealert-1.0.0.jar app.jar
COPY certs/ /tmp/certs/
RUN for f in /tmp/certs/*.cer; do \
      keytool -importcert -noprompt -alias "$(basename "$f" .cer)" \
        -file "$f" \
        -keystore "$JAVA_HOME/lib/security/cacerts" \
        -storepass changeit; \
    done && rm -rf /tmp/certs
ENTRYPOINT ["java", "-jar", "app.jar"]