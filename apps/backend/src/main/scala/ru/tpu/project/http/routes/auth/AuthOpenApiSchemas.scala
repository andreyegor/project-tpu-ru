package ru.tpu.project.http.routes.auth

object AuthOpenApiSchemas:
  case class CodeReq(code: String, codeVerifier: String)
