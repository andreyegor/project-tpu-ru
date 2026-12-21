package ru.tpu.project.core.domain.user.roles.student

import io.circe.parser.decode
import munit.FunSuite

class CourseAndSchoolSpec extends FunSuite:
  test("Course decoder parses known course name"):
    val json = "\"1\""

    assertEquals(decode[Course](json), Right(Course.First))

  test("Course decoder rejects unknown course name"):
    val json = "\"unknown\""

    assert(decode[Course](json).isLeft, "Expected invalid course to fail decoding")

  test("School decoder parses known school name"):
    val json = "\"ИШЭ\""

    assertEquals(decode[School](json), Right(School.ISHE))

  test("School decoder rejects unknown school name"):
    val json = "\"НЕТ\""

    assert(decode[School](json).isLeft, "Expected invalid school to fail decoding")
