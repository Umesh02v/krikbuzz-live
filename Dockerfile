FROM maven:3.9-eclipse-temurin-17
WORKDIR /app

# Use a Maven Central mirror to avoid HTTP 429 rate limits during Render builds.
COPY settings.xml /root/.m2/settings.xml
COPY pom.xml .
RUN mvn -B -ntp -s /root/.m2/settings.xml dependency:go-offline

COPY . .
RUN mvn -B -ntp -s /root/.m2/settings.xml -DskipTests package

CMD ["java","-jar","target/krikbuzz-1.0.jar"]
