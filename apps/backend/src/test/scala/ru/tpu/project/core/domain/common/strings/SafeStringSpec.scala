package ru.tpu.project.core.domain.common.strings

import munit.FunSuite

class SafeStringSpec extends FunSuite:
  test("accepts clean text within bounds"):
    val result = SafeString.from[0, 20]("Привет, мир")

    assert(result.isRight, "Expected clean text to pass profanity check")
    assertEquals(result.toOption.map(_.value), Some("Привет, мир"))

  test("accepts text regardless of content"):
    val words = List("ебать", "пизда", "хуй", "мудак")
    val results = words.map(word => word -> SafeString.from[0, 20](word))

    assert(
      results.forall(_._2.isRight),
      s"Expected all strings to pass, got results: ${results}"
    )
