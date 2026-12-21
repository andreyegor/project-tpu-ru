package ru.tpu.project.core.service.tag

import cats.data.EitherT
import cats.effect.IO
import munit.CatsEffectSuite
import org.scalamock.stubs.Stubs

import ru.tpu.project.core.algebra.repository.tag.TagGroupRepository
import ru.tpu.project.core.algebra.repository.tag.TagRepository
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.error.AccessError
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.project.tag.ProjectTag
import ru.tpu.project.core.domain.project.tag.ProjectTagId
import ru.tpu.project.core.domain.project.tag.TagGroup
import ru.tpu.project.core.domain.project.tag.TagGroupId
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.UserCapability
import ru.tpu.project.core.service.common.CheckCapabilities

class TagServiceSpec extends CatsEffectSuite, Stubs:

  val adminId: UserId = UserId(99)
  val hackerId: UserId = UserId(2)
  val testTagId: ProjectTagId = ProjectTagId.random
  val testGroupId: TagGroupId = TagGroupId.random

  val testTag = ProjectTag(
    tagId = testTagId,
    tagName = SafeString.unsafe[1, 64]("KFC"),
    groupId = testGroupId
  )

  val testGroup = TagGroup(
    groupId = testGroupId,
    groupName = SafeString.unsafe[1, 64]("Food")
  )

  val createReq = CreateTagRequest(tagName = "KFC", groupId = testGroupId)
  val updateReq = UpdateTagRequest(tagId = testTagId, tagName = "KFC", groupId = testGroupId)

  def checkCapsFor(privilegedId: UserId, cap: UserCapability): CheckCapabilities[IO] = new CheckCapabilities[IO]:
    def find(u: UserId) = EitherT.pure(if u == privilegedId then Set(cap) else Set.empty)
    def isSubset(u: UserId, caps: Set[UserCapability]) = find(u).map(c => caps.subsetOf(c))
    def subsetOrError(u: UserId, caps: Set[UserCapability]) =
      isSubset(u, caps).flatMap(b => EitherT.cond(b, (), AccessError.Forbidden("INSUFFICIENT_PERMISSIONS", "You do not have permission to do this."): AppError))

  trait BaseMockTagRepository extends TagRepository[IO]:
    override def findAll: EitherT[IO, RepositoryError, List[ProjectTag]] = EitherT.pure(List(testTag))
    override def findById(id: ProjectTagId): EitherT[IO, RepositoryError, Option[ProjectTag]] = EitherT.pure(Some(testTag))
    override def create(tag: ProjectTag): EitherT[IO, RepositoryError, Int] = EitherT.pure(1)
    override def update(tag: ProjectTag): EitherT[IO, RepositoryError, Int] = EitherT.pure(1)
    override def delete(id: ProjectTagId): EitherT[IO, RepositoryError, Int] = EitherT.pure(1)

  trait BaseMockTagGroupRepository extends TagGroupRepository[IO]:
    override def findAll: EitherT[IO, RepositoryError, List[TagGroup]] = EitherT.pure(List(testGroup))
    override def findById(id: TagGroupId): EitherT[IO, RepositoryError, Option[TagGroup]] = EitherT.pure(Some(testGroup))
    override def create(group: TagGroup): EitherT[IO, RepositoryError, Int] = EitherT.pure(1)
    override def update(group: TagGroup): EitherT[IO, RepositoryError, Int] = EitherT.pure(1)
    override def delete(id: TagGroupId): EitherT[IO, RepositoryError, Int] = EitherT.pure(1)

  test("createTag should succeed for user with CanEditTags"):
    val service = TagService.impl[IO](new BaseMockTagRepository {}, new BaseMockTagGroupRepository {}, checkCapsFor(adminId, UserCapability.CanEditTags))
    val result = service.createTag(adminId, createReq).value.unsafeRunSync()

    assert(result.isRight)

  test("createTag should fail with INSUFFICIENT_PERMISSIONS if user lacks capability"):
    val mockTagRepo = new BaseMockTagRepository:
      override def create(tag: ProjectTag): EitherT[IO, RepositoryError, Int] =
        fail("Не должен вызывать репозиторий, если нет прав!")

    val service = TagService.impl[IO](mockTagRepo, new BaseMockTagGroupRepository {}, checkCapsFor(adminId, UserCapability.CanEditTags))
    val result = service.createTag(hackerId, createReq).value.unsafeRunSync()

    assert(result.isLeft)
    result match
      case Left(AccessError.Forbidden(code, _)) => assertEquals(code, "INSUFFICIENT_PERMISSIONS")
      case _ => fail("Expected AccessError.Forbidden")

  test("findTag should return tag if it exists in DB"):
    val service = TagService.impl[IO](new BaseMockTagRepository {}, new BaseMockTagGroupRepository {}, checkCapsFor(adminId, UserCapability.CanEditTags))
    val result = service.findTag(testTagId).value.unsafeRunSync()

    assert(result.isRight)
    assertEquals(result.toOption.get.tagName.value, "KFC")

  test("findTag should fail with TAG_NOT_FOUND if tag does not exist"):
    val mockTagRepo = new BaseMockTagRepository:
      override def findById(id: ProjectTagId): EitherT[IO, RepositoryError, Option[ProjectTag]] =
        EitherT.pure(None)

    val service = TagService.impl[IO](mockTagRepo, new BaseMockTagGroupRepository {}, checkCapsFor(adminId, UserCapability.CanEditTags))
    val result = service.findTag(testTagId).value.unsafeRunSync()

    assert(result.isLeft)
    result match
      case Left(err: RepositoryError.NotFound) => assertEquals(err.code, "TAG_NOT_FOUND")
      case _ => fail("Expected RepositoryError.NotFound")

  test("updateTag should fail with INSUFFICIENT_PERMISSIONS for unauthorized user"):
    val service = TagService.impl[IO](new BaseMockTagRepository {}, new BaseMockTagGroupRepository {}, checkCapsFor(adminId, UserCapability.CanEditTags))
    val result = service.updateTag(hackerId, updateReq).value.unsafeRunSync()

    assert(result.isLeft)
    result match
      case Left(AccessError.Forbidden(code, _)) => assertEquals(code, "INSUFFICIENT_PERMISSIONS")
      case _ => fail("Expected INSUFFICIENT_PERMISSIONS")
