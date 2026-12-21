package ru.tpu.project.infra.repository

import munit.FunSuite

import ru.tpu.project.core.domain.user.roles.UserCapability

class UserDoobieSpec extends FunSuite:
  test("combineCapabilities respects excluded capabilities"):
    val roles = List("Default", "Student")
    val excluded = Set(UserCapability.CanApplyOnProjectRoles)

    val resultWithoutExclusion = UserDoobie.combineCapabilities(roles, Set.empty)
    val resultWithExclusion = UserDoobie.combineCapabilities(roles, excluded)

    assert(
      resultWithoutExclusion.contains(UserCapability.CanApplyOnProjectRoles),
      "Student capability should be present when not excluded"
    )
    assert(
      resultWithoutExclusion.contains(UserCapability.CanUpdateEmailByApi),
      "Default capability should remain available"
    )
    assert(
      !resultWithExclusion.contains(UserCapability.CanApplyOnProjectRoles),
      "Excluded capability should be removed from final set"
    )
