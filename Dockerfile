# Une seule recette pour les quatre services : docker build --build-arg MODULE=tour-service .
FROM maven:3.9-eclipse-temurin-17 AS build
ARG MODULE
WORKDIR /src
COPY ${MODULE}/pom.xml .
RUN mvn -q -B dependency:go-offline
COPY ${MODULE}/src src
RUN mvn -q -B package -DskipTests && cp target/*.jar /app.jar

FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
RUN adduser -D app && mkdir data && chown app data
USER app
COPY --from=build /app.jar app.jar
ENTRYPOINT ["java", "-jar", "app.jar"]
