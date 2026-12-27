FROM maven:3.9-eclipse-temurin-17
WORKDIR /app
COPY . .
RUN mvn -q -DskipTests package
CMD ["java","-jar","target/krikbuzz-1.0.jar"]
