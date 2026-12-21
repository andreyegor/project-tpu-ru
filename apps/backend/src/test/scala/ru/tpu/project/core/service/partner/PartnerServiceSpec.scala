package ru.tpu.project.core.service.partner

import cats.data.EitherT
import cats.effect.IO
import munit.CatsEffectSuite
import org.scalamock.stubs.Stubs

import ru.tpu.project.core.algebra.repository.partner.FindAllPartnersResult
import ru.tpu.project.core.algebra.repository.partner.PartnerRepository
import ru.tpu.project.core.domain.common.strings.SafeString
import ru.tpu.project.core.domain.error.AccessError
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.partner.ProjectPartner
import ru.tpu.project.core.domain.partner.ProjectPartnerId
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.UserCapability
import ru.tpu.project.core.service.common.CheckCapabilities

class PartnerServiceSpec extends CatsEffectSuite, Stubs:
  val adminId: UserId = UserId(99)
  val hackerId: UserId = UserId(2)
  val testPartnerIdStr = "12345678"
  val testPartnerId: ProjectPartnerId = ProjectPartnerId.unsafe(testPartnerIdStr)

  val createReq = CreatePartnerRequest(
    name = SafeString.trust("Yandex"),
    profilePicture = None
  )

  val dbPartner = ProjectPartner(
    projectPartnerId = testPartnerId,
    name = SafeString.unsafe[0, 127]("Yandex"),
    profilePicture = None
  )

  val mockCheckCapabilities = new CheckCapabilities[IO]:
    def find(u: UserId) = EitherT.pure(if u == adminId then Set(UserCapability.CanManagePartners) else Set.empty)
    def isSubset(u: UserId, caps: Set[UserCapability]) = find(u).map(c => caps.subsetOf(c))
    def subsetOrError(u: UserId, caps: Set[UserCapability]) =
      isSubset(u, caps).flatMap(b => EitherT.cond(b, (), AccessError.Forbidden("INSUFFICIENT_PERMISSIONS", "You do not have permission to do this."): AppError))

  test("createPartner should successfully create partner and return ID if user has CanManagePartners"):
    val mockPartnerRepo = new PartnerRepository[IO]:
      override def create(p: ProjectPartner): EitherT[IO, RepositoryError, ProjectPartner] =
        EitherT.pure(p) // Успешно сохранили

      override def find(id: ProjectPartnerId): EitherT[IO, RepositoryError, Option[ProjectPartner]] = ???

      override def findAll(query: String, offset: Int, limit: Int): EitherT[IO, RepositoryError, FindAllPartnersResult] = ???

    val service = PartnerService.impl[IO](mockPartnerRepo, mockCheckCapabilities)
    val result = service.createPartner(adminId, createReq).value.unsafeRunSync()

    result match
      case Right(response) =>
        // Проверяем, что вернулся именно CreatePartnerResponse и ID не пустой
        assert(response.partnerId.value.nonEmpty)
      case Left(err) => fail(s"Expected Right, but got Left: $err")

  test("createPartner should fail with INSUFFICIENT_PERMISSIONS if user lacks capability"):
    val mockPartnerRepo = new PartnerRepository[IO]:
      override def create(p: ProjectPartner): EitherT[IO, RepositoryError, ProjectPartner] =
        fail("Репозиторий не должен вызываться, если нет прав!")

      override def find(id: ProjectPartnerId): EitherT[IO, RepositoryError, Option[ProjectPartner]] = ???

      override def findAll(query: String, offset: Int, limit: Int): EitherT[IO, RepositoryError, FindAllPartnersResult] = ???

    val service = PartnerService.impl[IO](mockPartnerRepo, mockCheckCapabilities)
    val result = service.createPartner(hackerId, createReq).value.unsafeRunSync()

    result match
      case Left(AccessError.Forbidden(code, _)) => assertEquals(code, "INSUFFICIENT_PERMISSIONS")
      case _ => fail("Expected INSUFFICIENT_PERMISSIONS")

  test("getPartner should return PartnerResponse if partner exists"):
    val mockPartnerRepo = new PartnerRepository[IO]:
      override def create(p: ProjectPartner): EitherT[IO, RepositoryError, ProjectPartner] = ???

      override def find(id: ProjectPartnerId): EitherT[IO, RepositoryError, Option[ProjectPartner]] =
        if (id == testPartnerId) EitherT.pure(Some(dbPartner))
        else EitherT.pure(None)

      override def findAll(query: String, offset: Int, limit: Int): EitherT[IO, RepositoryError, FindAllPartnersResult] = ???

    val service = PartnerService.impl[IO](mockPartnerRepo, mockCheckCapabilities)
    val result = service.getPartner(testPartnerId).value.unsafeRunSync()

    result match
      case Right(response) =>
        // Проверяем, что маппинг в PartnerResponse прошел успешно
        assertEquals(response.id.value, testPartnerIdStr)
        assertEquals(response.name.value, "Yandex")
        assertEquals(response.profilePicture, None)
      case Left(err) => fail(s"Expected Right, but got Left: $err")

  test("getPartner should fail with PARTNER_NOT_FOUND if partner does not exist"):
    val mockPartnerRepo = new PartnerRepository[IO]:
      override def create(p: ProjectPartner): EitherT[IO, RepositoryError, ProjectPartner] = ???

      override def find(id: ProjectPartnerId): EitherT[IO, RepositoryError, Option[ProjectPartner]] = EitherT.pure(None)

      override def findAll(query: String, offset: Int, limit: Int): EitherT[IO, RepositoryError, FindAllPartnersResult] = ???

    val service = PartnerService.impl[IO](mockPartnerRepo, mockCheckCapabilities)
    val fakeId = ProjectPartnerId.unsafe("00000000")
    val result = service.getPartner(fakeId).value.unsafeRunSync()

    result match
      case Left(RepositoryError.NotFound(code, _)) => assertEquals(code, "PARTNER_NOT_FOUND")
      case _ => fail("Expected PARTNER_NOT_FOUND")

  test("findPartners should return PartnerListResponse with mapped partners"):
    val mockPartnerRepo = new PartnerRepository[IO]:
      override def create(p: ProjectPartner): EitherT[IO, RepositoryError, ProjectPartner] = ???
      override def find(id: ProjectPartnerId): EitherT[IO, RepositoryError, Option[ProjectPartner]] = ???
      override def findAll(query: String, offset: Int, limit: Int): EitherT[IO, RepositoryError, FindAllPartnersResult] =
        EitherT.pure(FindAllPartnersResult(List(dbPartner), 1L, offset, limit))

    val service = PartnerService.impl[IO](mockPartnerRepo, mockCheckCapabilities)
    val result = service.findPartners("Yandex", 0, 10).value.unsafeRunSync()

    result match
      case Right(response) =>
        assertEquals(response.total, 1L)
        assertEquals(response.partners.size, 1)
        assertEquals(response.partners.head.id, testPartnerId)
        assertEquals(response.partners.head.name.value, "Yandex")
      case Left(err) => fail(s"Expected Right, but got Left: $err")
