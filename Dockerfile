FROM eclipse-temurin:21-jre
ARG SERVICE
WORKDIR /app
COPY ${SERVICE}/build/libs/${SERVICE}-0.0.1-SNAPSHOT.jar /app/service.jar
USER 10001
ENTRYPOINT ["java","-jar","/app/service.jar"]
