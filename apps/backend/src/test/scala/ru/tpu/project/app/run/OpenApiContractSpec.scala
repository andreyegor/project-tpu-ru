package ru.tpu.project.app.run

import cats.effect.IO
import fs2.io.file.Files
import io.circe.Json
import io.circe.yaml.parser
import munit.CatsEffectSuite

import java.nio.file.Files as JFiles

class OpenApiContractSpec extends CatsEffectSuite:
  // GenerateOpenApi writes relative to apps/backend. Give it a temporary repository
  // layout so running tests never overwrites the developer's contract.
  private val contract = ResourceSuiteLocalFixture("openapi",
    Files[IO].tempDirectory.evalMap: root =>
      IO.blocking:
        val base = root.toNioPath
        val backend = JFiles.createDirectories(base.resolve("apps/backend"))
        val contracts = JFiles.createDirectories(base.resolve("contracts"))
        TestJvm.run("ru.tpu.project.app.run.GenerateOpenApi", directory = backend)
        parser.parse(JFiles.readString(contracts.resolve("openapi.yaml"))).fold(throw _, identity)
  )
  override def munitFixtures = List(contract)

  private def at(node: Json, path: String*)(using munit.Location): Json =
    path.foldLeft(node): (current, key) =>
      current.hcursor.downField(key).focus.getOrElse(fail(s"Missing $key in ${path.mkString(" / ")}"))

  private def operation(path: String, method: String)(using munit.Location): Json =
    at(contract(), "paths", path, method)

  test("operation IDs are unique and all local schema references resolve"):
    val paths = at(contract(), "paths").asObject.get.values
    val ids = paths.flatMap(_.asObject.get.values).map(op => at(op, "operationId").asString.get).toList
    assert(ids.nonEmpty)
    assertEquals(ids.distinct, ids)

    val schemas = at(contract(), "components", "schemas").asObject.get.keys.toSet
    val refs = contract().findAllByKey("$ref").flatMap(_.asString).filter(_.startsWith("#/components/schemas/"))
    assert(refs.nonEmpty)
    assertEquals(refs.map(_.stripPrefix("#/components/schemas/")).toSet.diff(schemas), Set.empty[String])

  test("project PATCH advertises its three discriminated payloads while status POST allows an omitted body"):
    val patch = at(operation("/projects/{projectId}", "patch"), "requestBody")
    assertEquals(at(patch, "required"), Json.True)
    assertEquals(at(patch, "content", "application/json", "schema", "$ref"), Json.fromString("#/components/schemas/UpdateProjectRequest"))
    val update = at(contract(), "components", "schemas", "UpdateProjectRequest")
    val discriminator = at(update, "discriminator")
    assertEquals(at(discriminator, "propertyName"), Json.fromString("type"))
    val mapping = at(discriminator, "mapping").asObject.get
    assertEquals(mapping.keys.toSet, Set("Study", "Case", "Real"))
    assertEquals(mapping.values.toSet, at(update, "oneOf").asArray.get.map(at(_, "$ref")).toSet)
    val post = operation("/projects/{projectId}/status/{status}", "post")
    assertEquals(at(post, "requestBody", "required"), Json.False)
    assert(at(post, "responses", "204").isObject)

  test("checkpoint editing and profile PATCH expose the same methods and cookies as the HTTP clients"):
    val checkpoints = "/projects/checkpoints/{checkpointId}"
    assert(at(operation(checkpoints, "get"), "responses", "200").isObject)
    List((checkpoints, "put"), (checkpoints, "delete"), ("/users/me", "patch")).foreach: (path, method) =>
      val endpoint = operation(path, method)
      val inputs = at(endpoint, "parameters").asArray.get
      assert(inputs.exists(p => at(p, "in").asString.contains("cookie") && at(p, "name").asString.contains("accessToken")))
      assert(at(endpoint, "responses", "200").isObject)
