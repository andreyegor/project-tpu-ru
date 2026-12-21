package ru.tpu.project.core.domain.common.strings

import munit.FunSuite

class LimitedStringSpec extends FunSuite:
  test("from returns value when within bounds"):
    val result = LimitedString.from[1, 5]("hello")

    assert(result.isRight, "Expected successful validation for in-range length")
    assertEquals(result.toOption.map(_.value), Some("hello"))

  test("from rejects strings shorter than minimum"):
    val result = LimitedString.from[2, 5]("a")

    assert(result.isLeft, "Expected validation error for short string")

  test("from rejects strings longer than maximum"):
    val result = LimitedString.from[0, 2]("toolong")

    assert(result.isLeft, "Expected validation error for long string")
