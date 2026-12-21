package ru.tpu.project.core.domain.common.strings

import munit.FunSuite

class EmailSpec extends FunSuite:
  test("accepts valid email address with proper domain"):
    val result = Email.from("user@example.com")

    assert(result.isRight, "Expected a valid email to pass")
    assertEquals(result.toOption.map(_.toString), Some("user@example.com"))

  test("rejects email without dot in domain"):
    val result = Email.from("user@example")

    assert(result.isLeft, "Expected missing domain dot to be invalid")

  test("rejects email with domain starting with dot"):
    val result = Email.from("user@.example.com")

    assert(result.isLeft, "Expected domain starting with dot to be invalid")
