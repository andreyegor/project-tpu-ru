FROM sbtscala/scala-sbt:eclipse-temurin-17.0.4_1.7.1_3.2.0 AS builder

WORKDIR /app
COPY . .

RUN sbt 'set assembly / mainClass := Some("ru.tpu.project.app.run.prod.Main")' clean assembly && \
	JAR_PATH=$(find /app/target -type f -name project-tpu-ru.jar | head -n 1) && \
	test -n "$JAR_PATH" && \
	cp "$JAR_PATH" /app/app.jar

FROM eclipse-temurin:24-jdk-alpine

WORKDIR /app
COPY --from=builder /app/app.jar ./app.jar

ENTRYPOINT ["java", "--enable-native-access=ALL-UNNAMED", "-jar", "app.jar"]