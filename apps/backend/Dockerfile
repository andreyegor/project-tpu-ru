FROM sbtscala/scala-sbt:eclipse-temurin-alpine-25.0.1_8_1.12.9_2.13.18 AS builder
WORKDIR /app
COPY build.sbt ./
COPY project/build.properties project/plugins.sbt ./project/
RUN sbt update
COPY src/main/ ./src/main/
RUN sbt 'set assembly / mainClass := Some("ru.tpu.project.app.run.prod.Main")' assembly

FROM eclipse-temurin:25-jre-alpine
WORKDIR /app
COPY --from=builder /app/target/scala-*/project-tpu-ru.jar ./app.jar
ENTRYPOINT ["java", "--enable-native-access=ALL-UNNAMED", "-jar", "app.jar"]
