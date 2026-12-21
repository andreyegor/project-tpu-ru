import sbtassembly.AssemblyPlugin.autoImport._

val Http4sVersion = "0.23.30"
val MunitVersion = "1.1.1"
val LogbackVersion = "1.5.18"
val MunitCatsEffectVersion = "2.1.0"
val DoobieVersion = "1.0.0-RC9"
val Fs2Version = "3.12.0"
val CirceVersion = "0.14.7"
val JansiVersion = "2.4.2"
val Argon2JvmVersion = "2.12"
val JwtVersion = "11.0.2"
val FlywayVersion = "11.10.5"
val PostgresqlVersion = "42.7.7"
val JnanoidVersion = "2.0.0"
val ChimneyVersion = "1.8.2"
val ScalaMockVersion = "7.5.5"
val TapirVersion = "1.13.15"
val PgvectorVersion = "0.1.6"

inThisBuild(
  List(
    scalaVersion := "3.7.1",
    semanticdbEnabled := true
  )
)

lazy val root = (project in file("."))
  .settings(
    organization := "tpu",
    name := "showcase-backend",
    version := "0.1.1",
    coverageMinimumStmtTotal := 63.0,
    coverageMinimumBranchTotal := 38.0,
    coverageFailOnMinimum := true,
    scalaVersion := "3.7.1",
    libraryDependencies ++= Seq(
      "org.http4s" %% "http4s-ember-server" % Http4sVersion,
      "org.http4s" %% "http4s-ember-client" % Http4sVersion,
      "org.http4s" %% "http4s-circe" % Http4sVersion,
      "org.http4s" %% "http4s-dsl" % Http4sVersion,
      "com.softwaremill.sttp.tapir" %% "tapir-core" % TapirVersion,
      "com.softwaremill.sttp.tapir" %% "tapir-http4s-server" % TapirVersion,
      "com.softwaremill.sttp.tapir" %% "tapir-json-circe" % TapirVersion,
      "com.softwaremill.sttp.tapir" %% "tapir-openapi-docs" % TapirVersion,
      "com.softwaremill.sttp.apispec" %% "openapi-circe-yaml" % "0.11.8",
      "io.circe" %% "circe-core" % CirceVersion,
      "io.circe" %% "circe-parser" % CirceVersion,
      "io.circe" %% "circe-generic" % CirceVersion,
      "co.fs2" %% "fs2-core" % Fs2Version,
      "co.fs2" %% "fs2-io" % Fs2Version,
      "org.tpolecat" %% "doobie-core" % DoobieVersion,
      "org.tpolecat" %% "doobie-hikari" % DoobieVersion,
      "org.tpolecat" %% "doobie-postgres" % DoobieVersion,
      "org.tpolecat" %% "doobie-postgres-circe" % DoobieVersion,
      "com.github.jwt-scala" %% "jwt-circe" % JwtVersion,
      "de.mkammerer" % "argon2-jvm" % Argon2JvmVersion,
      "org.scalameta" %% "munit" % MunitVersion % Test,
      "org.typelevel" %% "munit-cats-effect" % MunitCatsEffectVersion % Test,
      "org.scalamock" %% "scalamock" % ScalaMockVersion % Test,
      "ch.qos.logback" % "logback-classic" % LogbackVersion,
      "org.fusesource.jansi" % "jansi" % JansiVersion,
      "org.flywaydb" % "flyway-core" % FlywayVersion,
      "org.flywaydb" % "flyway-database-postgresql" % FlywayVersion,
      "org.postgresql" % "postgresql" % PostgresqlVersion,
      "com.aventrix.jnanoid" % "jnanoid" % JnanoidVersion,
      "io.scalaland" %% "chimney" % ChimneyVersion,
      "com.pgvector" % "pgvector" % PgvectorVersion
    ),
    testFrameworks += new TestFramework("munit.Framework"),
    javaOptions += "-Dfile.encoding=UTF-8"
  )

scalacOptions ++= Seq(
  "-rewrite",
  "-indent",
  "-Xmax-inlines",
  "128"
)

assembly / assemblyMergeStrategy := {
  case PathList("META-INF", "MANIFEST.MF") => MergeStrategy.discard
  case PathList("META-INF", "services", _*) => MergeStrategy.concat
  case "reference.conf" => MergeStrategy.concat
  case "application.conf" => MergeStrategy.concat
  case _ => MergeStrategy.first
}

assembly / assemblyJarName := "project-tpu-ru.jar"

Compile / run / fork := true
Compile / run / envVars := Map(
  "JDBC_DATABASE_URL" -> sys.env.getOrElse("JDBC_DATABASE_URL", ""),
  "TOKENS_SECRET_KEY" -> sys.env.getOrElse("TOKENS_SECRET_KEY", ""),
  "TOKENS_ENCRYPTION_KEY" -> sys.env.getOrElse("TOKENS_ENCRYPTION_KEY", ""),
  "TPU_API_KEY" -> sys.env.getOrElse("TPU_API_KEY", ""),
  "TPU_OAUTH_CLIENT_ID" -> sys.env.getOrElse("TPU_OAUTH_CLIENT_ID", ""),
  "TPU_OAUTH_CLIENT_SECRET" -> sys.env.getOrElse("TPU_OAUTH_CLIENT_SECRET", ""),
  "TPU_API_DOMAIN" -> sys.env.getOrElse("TPU_API_DOMAIN", ""),
  "TPU_OAUTH_DOMAIN" -> sys.env.getOrElse("TPU_OAUTH_DOMAIN", ""),
  "TPU_OAUTH_REDIRECT_URI" -> sys.env.getOrElse("TPU_OAUTH_REDIRECT_URI", ""),
  "UPLOAD_DIR" -> sys.env.getOrElse("UPLOAD_DIR", ""),
  "PUBLIC_BASE_URL" -> sys.env.getOrElse("PUBLIC_BASE_URL", "")
)
