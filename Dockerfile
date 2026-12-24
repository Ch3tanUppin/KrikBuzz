FROM eclipse-temurin:21-jre
WORKDIR /srv
COPY target/live-1.0.jar app.jar
USER 10001
ENTRYPOINT ["java","-XX:MaxRAMPercentage=65","-jar","app.jar"]
