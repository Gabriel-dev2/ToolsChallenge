# syntax=docker/dockerfile:1

# Build da aplicação com a mesma versão de Java exigida pelo projeto.
FROM maven:3.9.11-eclipse-temurin-25 AS build

WORKDIR /workspace

# Aproveita o cache das dependências Maven entre builds.
COPY pom.xml .
COPY .mvn/ .mvn/
COPY mvnw .
RUN chmod +x mvnw && ./mvnw -B -ntp dependency:go-offline

COPY src/ src/
RUN ./mvnw -B -ntp clean package

# Imagem final menor, contendo apenas o runtime Java e o JAR.
FROM eclipse-temurin:25-jre

WORKDIR /app

RUN groupadd --system app && useradd --system --uid 10001 --gid app app
COPY --from=build --chown=app:app /workspace/target/toolschallenge-0.0.1-SNAPSHOT.jar /app/app.jar

USER app

EXPOSE 8080

ENV SPRING_PROFILES_ACTIVE=dev \
    JAVA_OPTS="-XX:MaxRAMPercentage=75.0"

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
