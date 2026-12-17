FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
COPY src src
RUN mvn -B -ntp package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/target/flowmind-*.jar app.jar
USER 10001
ENTRYPOINT ["java","-jar","app.jar"]
