package ru.tpu.project.integration

import cats.effect.IO
import cats.syntax.all.*
import doobie.Transactor
import doobie.implicits.*
import munit.CatsEffectSuite
import org.http4s.Method.*

import java.time.Instant
import java.time.YearMonth

import ru.tpu.project.app.run.dev
import ru.tpu.project.app.run.prod
import ru.tpu.project.core.algebra.crypto.Hasher
import ru.tpu.project.core.domain.complaint.*
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.proposal.*
import ru.tpu.project.core.domain.project.role.ProjectRoleId
import ru.tpu.project.core.domain.project.role.application.*
import ru.tpu.project.core.domain.project.sprint.*
import ru.tpu.project.core.domain.score.*
import ru.tpu.project.core.domain.session.*
import ru.tpu.project.core.domain.uniapi.oauth.*
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.student.Course
import ru.tpu.project.core.domain.user.roles.student.School
import ru.tpu.project.infra.crypto.Sha256Hasher
import ru.tpu.project.infra.repository.*
import ru.tpu.project.integration.TestApi.*

/** All database scenarios share one suite so resets cannot run concurrently. */
trait RepositoryScenarios extends CatsEffectSuite:
  override def munitIgnore: Boolean = !sys.env.contains("TPU_TEST_POSTGRES_PORT")
  private val api = ResourceSuiteLocalFixture("postgres", TestApi.resource)
  override def munitFixtures = if munitIgnore then Nil else List(api)

  protected def scenario(name: String)(run: TestApi => IO[Unit])(using munit.Location): Unit =
    test(name):
      val backend = api()
      backend.reset *> run(backend)

  // Use different connection zones even when the CI runner and its PostgreSQL container both use UTC.
  private def writer(xa: Transactor[IO]): Transactor[IO] =
    xa.copy(strategy0 = xa.strategy.copy(before =
      xa.strategy.before *> sql"SET LOCAL TIME ZONE 'Asia/Tomsk'".update.run.void
    ))

  scenario("dev and prod can reopen the migrated test database without reapplying migrations"): backend =>
    def versions(xa: Transactor[IO]) =
      sql"SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank".query[String].to[List].transact(xa)
    val d = dev.Repository.Secrets(testJdbc)
    val p = prod.Repository.Secrets(testJdbc)
    for
      expected <- versions(backend.xa)
      _ = assert(expected.nonEmpty)
      devResult <- dev.Repository.migrate[IO](d)
      _ = assertEquals(devResult.migrationsExecuted, 0)
      _ <- dev.Repository.postgresTransactor[IO](d).use(xa => assertIO(versions(xa), expected))
      prodResult <- prod.Repository.migrate[IO](p)
      _ = assertEquals(prodResult.migrationsExecuted, 0)
      _ <- prod.Repository.postgresTransactor[IO](p).use(xa => assertIO(versions(xa), expected))
    yield ()

  scenario("V15 preserves legacy local dates and revocation when reading from a different time zone"): backend =>
    import doobie.postgres.implicits.*
    import scala.io.Source
    import scala.util.Using

    val loadMigration = IO.blocking:
      Using.resource(Source.fromResource("db/migration/V15__session_timestamps.sql"))(_.mkString)

    // Isolate both legacy tables in pg_temp. The writer uses different UTC offsets
    // in January and July, so a fixed offset would change one of the two instants.
    loadMigration.flatMap: migration =>
      val upgrade =
        for
          _ <- sql"SET LOCAL search_path TO pg_temp".update.run
          _ <- sql"SET LOCAL TIME ZONE 'America/Los_Angeles'".update.run
          _ <- sql"""CREATE TEMP TABLE sessions
          (issued_at TIMESTAMP NOT NULL, expires_at TIMESTAMP NOT NULL, is_revoked BOOLEAN NOT NULL)
          ON COMMIT DROP""".update.run
          _ <- sql"CREATE TEMP TABLE oauth_sessions (LIKE sessions) ON COMMIT DROP".update.run
          _ <- sql"INSERT INTO sessions VALUES ('2028-01-15 02:00:00', '2028-01-16 02:00:00', false)".update.run
          _ <- sql"INSERT INTO oauth_sessions VALUES ('2028-07-14 23:00:00', '2028-07-15 23:00:00', true)".update.run
          _ <- doobie.Fragment.const(migration).update.run
          _ <- sql"SET LOCAL TIME ZONE 'UTC'".update.run
          rows <- sql"""SELECT issued_at, expires_at, is_revoked FROM sessions
          UNION ALL SELECT issued_at, expires_at, is_revoked FROM oauth_sessions
          ORDER BY issued_at""".query[(Instant, Instant, Boolean)].to[List]
        yield rows
      assertIO(upgrade.transact(backend.xa),
        List(
          (Instant.parse("2028-01-15T10:00:00Z"), Instant.parse("2028-01-16T10:00:00Z"), false),
          (Instant.parse("2028-07-15T06:00:00Z"), Instant.parse("2028-07-16T06:00:00Z"), true)
        ))

  scenario("OAuth cleanup selects the latest active session per user and revokes only stale groups"): backend =>
    val repo = backend.modules.oauthSessionRepo
    val writes = OauthSessionsDoobie.impl(writer(backend.xa))
    val now = Instant.parse("2028-03-01T10:00:00Z")
    def session(uid: Int, age: Long) =
      OauthLongTermSession.create(UserId(uid), EncryptedOAuthRefreshToken("fixture"), now.minusSeconds(age))
    val day = 86400L
    val threshold = session(2, 3 * day)
    val fresh = session(5, 3 * day - 1)
    val records = List(session(2, 4 * day), threshold, session(2, 0).copy(isRevoked = true), session(5, 5 * day), fresh)
    for
      _ <- records.traverse_(s => writes.create(s).value.rethrow)
      _ <- assertIO(repo.findLastByUserId(UserId(2)).value.rethrow, Some(threshold))
      expired <- repo.findNewestOlderThanAndRevoke(3, now).value.rethrow
      _ = assertEquals(expired, List(UserId(2) -> threshold))
      _ <- assertIO(repo.findLastByUserId(UserId(2)).value.rethrow, None)
      _ <- assertIO(repo.findLastByUserId(UserId(5)).value.rethrow, Some(fresh))
      _ <- assertIO(repo.findNewestOlderThanAndRevoke(3, now).value.rethrow, Nil)
      active <- sql"SELECT user_id FROM oauth_sessions WHERE NOT is_revoked".query[Int].to[List].transact(backend.xa)
    yield assertEquals(active, List(5, 5))

  scenario("revokeAll is idempotent and keeps unrelated sessions valid"): backend =>
    val repo = backend.modules.sessionRepo
    val writes = SessionDoobie.impl(writer(backend.xa))
    given Hasher = Sha256Hasher.impl
    def userSession(id: Int, label: String) = Session.create(UserId(id), SessionRefreshToken(label), Instant.parse("2028-02-01T10:00:00Z"))
    val first = userSession(2, "first")
    val other = userSession(5, "other")
    for
      _ <- List(first, userSession(2, "second"), other).traverse_(s => writes.create(s).value.rethrow)
      _ <- assertIO(repo.revokeAll(UserId(2)).value.rethrow, 2)
      _ <- assertIO(repo.revokeAll(UserId(2)).value.rethrow, 0)
      _ <- assertIO(repo.findAndRevoke(first.tokenHash).value.rethrow, None)
      revoked <- repo.findAndRevoke(other.tokenHash).value.rethrow
    yield assertEquals(revoked, Some(other.copy(isRevoked = true)))

  scenario("sprints include the start and end dates and repeated generation cannot duplicate rows"): backend =>
    val repo = backend.modules.sprintRepo
    val (first, second) = Sprint.calculateDefaultSprints(YearMonth.of(2028, 2)).toOption.get
    for
      _ <- repo.saveMany(Nil).value.rethrow
      _ <- assertIO(repo.findCurrentSprints(first.startDate).value.rethrow, Nil)
      _ <- repo.saveMany(List(second, first)).value.rethrow
      _ <- repo.saveMany(List(first, second)).value.rethrow
      _ <- assertIO(repo.findCurrentSprints(first.startDate.minusDays(1)).value.rethrow, Nil)
      _ <- assertIO(repo.findCurrentSprints(first.endDate).value.rethrow, List(first))
      _ <- assertIO(repo.findCurrentSprints(second.startDate).value.rethrow, List(second))
      _ <- assertIO(repo.findCurrentSprints(second.endDate).value.rethrow, List(second))
      _ <- assertIO(repo.findCurrentSprints(second.endDate.plusDays(1)).value.rethrow, Nil)
    yield ()

  scenario("wallet upserts preserve discipline and store amounts, and both transaction origins are auditable"): backend =>
    import backend.*
    val repo = StudentWalletDoobie.impl(xa)
    val uid = UserId(2)
    def score(i: Int) = ScoreAmount.fromInt(i).toOption.get
    val original = StudentWallet.create(score(60), score(58), ScoreAmount.Zero).toOption.get
    val earned = original.addEarnedHours(score(5))
    val (first, _) = Sprint.calculateDefaultSprints(YearMonth.of(2024, 2)).toOption.get
    val now = Instant.parse("2024-02-14T12:00:00Z")
    for
      id <- ProjectData.create(backend)
      _ <- modules.sprintRepo.saveMany(List(first)).value.rethrow
      _ <- repo.saveWallet(uid, original).value.rethrow
      _ <- assertIO(repo.findWallet(uid).value.rethrow, original)
      _ <- repo.saveWallet(uid, earned).value.rethrow
      _ <- assertIO(repo.findWallet(uid).value.rethrow, earned)
      credit = ScoreTransaction(TransactionId.random, uid, score(5), true,
        TransactionType.EarnedFromSprint(first.sprintId, ProjectId.unsafe(id), WeekNumber.Second), now)
      correction = ScoreTransaction(TransactionId.random, uid, score(1), false,
        TransactionType.AdminAdjustment("Перерасчёт", UserId(1)), now.plusSeconds(1))
      _ <- repo.addTransaction(credit).value.rethrow
      _ <- repo.addTransaction(correction).value.rethrow
      repeated <- repo.addTransaction(credit).value
      _ = assertEquals(repeated.left.map(_.code), Left("CONFLICT"))
      history <- sql"""SELECT tx_type, amount, is_credit, sprint_id, project_id, week_number, admin_id, reason
                       FROM score_transactions WHERE student_id = $uid ORDER BY created_at"""
        .query[(String, Int, Boolean, Option[SprintId], Option[String], Option[Int], Option[Int], Option[String])].to[List].transact(xa)
    yield
      assertEquals(history.size, 2)
      assertEquals(history.head, ("EarnedFromSprint", 5, true, Some(first.sprintId), Some(id), Some(2), None, None))
      assertEquals(history.last, ("AdminAdjustment", 1, false, None, None, None, Some(1), Some("Перерасчёт")))

  scenario("complaint lookup distinguishes missing rows and keeps the moderator and decision after review"): backend =>
    val repo = ComplaintDoobie.impl(backend.xa)
    val now = Instant.parse("2028-01-03T11:00:00Z")
    for
      _ <- assertIO(repo.find(ComplaintId.random).value.rethrow, None)
      id <- repo.create(UserId(2), UserId(5), "Ошибка в профиле", now).value.rethrow
      pending <- repo.find(id).value.rethrow
      _ = assertEquals(pending.map(_.status), Some(ComplaintStatus.Pending))
      _ <- backend.moderator.noContent(PUT, s"/moderation/complaints/${id.value}", json("""{"status":"Dismissed"}"""))
      closed <- repo.find(id).value.rethrow
    yield
      val item = closed.get
      assertEquals(item.reporterId, UserId(2))
      assertEquals(item.targetUserId, UserId(5))
      assertEquals(item.status, ComplaintStatus.Dismissed)
      assertEquals(item.resolvedBy, Some(UserId(4)))
      assert(item.resolvedAt.isDefined)

  scenario("a review cannot replace the decision of an earlier reviewer or create a missing proposal"): backend =>
    import backend.*
    val repo = ProjectProposalDoobie.impl(xa)
    val now = Instant.parse("2028-03-01T10:00:00Z")
    def approve(id: ProposalId) = repo.updateStatus(id, ProposalStatus.Approved, UserId(1), None, now.plusSeconds(1)).value
    for
      missing <- approve(ProposalId.random)
      _ = assertEquals(missing.left.map(_.code), Left("PROPOSAL_NOT_FOUND"))
      (project, _) <- ProjectData.recruit(backend)
      _ <- mentor.request(PATCH, s"/projects/$project", json(s"""{"type":"Study","title":"${ProjectData.updatedTitle}"}"""))
      id <- mentor.request(GET, s"/projects/$project/proposal").map(_.field[ProposalId]("id"))
      _ <- repo.updateStatus(id, ProposalStatus.Rejected, UserId(4), None, now).value.rethrow
      again <- approve(id)
      _ = assertEquals(again.left.map(_.code), Left("INVALID_PROPOSAL_STATUS"))
      saved <- repo.findById(id).value.rethrow
    yield
      assertEquals(saved.map(_.status), Some(ProposalStatus.Rejected))
      assertEquals(saved.flatMap(_.moderatorId), Some(UserId(4)))
      assertEquals(saved.flatMap(_.reviewedAt), Some(now))

  scenario("a concurrent approval cannot assign a second student after the last place was filled"): backend =>
    import backend.*
    import ProjectData.*
    val repo = ApplicationDoobie.impl(xa)
    for
      (project, role) <- recruit(backend)
      one <- student.create("/applications", applyFor(role), "applicationId")
      two <- secondStudent.create("/applications", applyFor(role), "applicationId")
      first = ProjectRoleApplicationId.unsafe(one)
      second = ProjectRoleApplicationId.unsafe(two)
      roleId = ProjectRoleId.unsafe(role)
      results <- (repo.approve(first, UserId(2), roleId).value.rethrow, repo.approve(second, UserId(5), roleId).value.rethrow).parTupled
      _ = assertEquals(List(results._1, results._2).count(_.approved), 1)
      _ = assert(!results._1.hasFreeSpots && !results._2.hasFreeSpots)
      (winner, other, user) = if results._1.approved then (first, second, 2) else (second, first, 5)
      _ <- repo.updateStatus(other, ProjectRoleApplicationStatus.Closed).value.rethrow
      accepted <- repo.findById(winner).value.rethrow
      closed <- repo.findById(other).value.rethrow
      team <- guest.request(GET, s"/projects/$project/team")
    yield
      assertEquals(accepted.map(_.status), Some(ProjectRoleApplicationStatus.Approved))
      assertEquals(closed.map(_.status), Some(ProjectRoleApplicationStatus.Closed))
      assertEquals(team.asArray.get.map(_.field[Int]("userId")).toList, List(user))

  scenario("catalogue mappings preserve individual courses and schools as well as arrays"): backend =>
    import backend.xa
    val courses = Course.values
    val schools = School.values
    for
      result <- sql"SELECT $courses::text[], $schools::text[]".query[(Array[Course], Array[School])].unique.transact(xa)
      _ = assertEquals(result._1.toList, courses.toList)
      _ = assertEquals(result._2.toList, schools.toList)
      details <- sql"SELECT ${Course.SecondMag: Course}::text, ${School.ISHITR: School}::text".query[(Course, School)].unique.transact(xa)
      _ = assertEquals(details, (Course.SecondMag, School.ISHITR))
      badCourse <- sql"SELECT '7'::text".query[Course].unique.transact(xa).attempt
      badSchool <- sql"SELECT 'Неизвестная школа'::text".query[School].unique.transact(xa).attempt
    yield
      assert(badCourse.isLeft)
      assert(badSchool.isLeft)

  scenario("catalogue repositories protect referenced platforms and tag groups and support empty ID lists"): backend =>
    import backend.*
    import ru.tpu.project.core.domain.project.platform.PlatformId
    import ru.tpu.project.core.domain.project.tag.TagGroupId
    val platforms = PlatformDoobie.impl(xa)
    val groups = TagGroupDoobie.impl(xa)
    for
      _ <- assertIO(platforms.findByIds(Nil).value.rethrow, Nil)
      _ <- assertIO(SkillsDoobie.impl(xa).findByIds(Nil).value.rethrow, Nil)
      _ <- ProjectData.create(backend)
      response <- guest.request(GET, "/tag-groups")
      group = response.asArray.get.head.field[TagGroupId]("groupId")
      linked <- sql"SELECT platform_id FROM project_platform_links LIMIT 1".query[String].unique.transact(xa)
      deletedPlatform <- platforms.delete(PlatformId.unsafe(linked)).value
      deletedGroup <- groups.delete(group).value
      _ = assertEquals(deletedPlatform.left.map(_.code), Left("CONFLICT"))
      _ = assertEquals(deletedGroup.left.map(_.code), Left("CONFLICT"))
      _ <- assertIO(guest.request(GET, "/tag-groups"), response)
      preserved <- guest.request(GET, s"/platforms/$linked")
    yield assertEquals(preserved.field[String]("platformId"), linked)

  scenario("university login provisions a default user and removes only an obsolete student role"): backend =>
    import ru.tpu.project.core.domain.user.roles.default.Default
    import ru.tpu.project.core.domain.user.roles.student.Student
    import ru.tpu.project.core.service.auth.AuthService
    given Hasher = Sha256Hasher.impl
    val m = backend.modules
    // Use the dev/prod provisioning policy with an in-memory local identity provider.
    val repo = UserDoobie.impl(backend.xa)
    val auth = AuthService.impl(m.tokensBuilder, m.uniApiClient, repo, m.sessionRepo, m.oauthSessionRepo, m.tokenEncryptor)
    def login(code: String) = auth.login(code, "verifier", None).value.rethrow
    def roles(id: Int) = repo.find(UserId(id)).value.rethrow.map(_.get.roles)
    for
      _ <- login("local-user")
      newUser <- roles(7)
      _ = assertEquals(newUser, Set[ru.tpu.project.core.domain.user.roles.Role](Default(UserId(7))))
      _ <- login("local-user")
      _ <- assertIO(roles(7), newUser)
      enrolled <- roles(5)
      _ = assert(enrolled.exists(_.isInstanceOf[Student]))
      _ <- login("local-teacher")
      former <- roles(5)
      _ = assertEquals(former, enrolled.filterNot(_.isInstanceOf[Student]))
      _ <- assertIO(sql"SELECT user_id FROM user_student_details".query[Int].to[List].transact(backend.xa), List(2))
      _ <- assertIO(sql"SELECT count(*) FROM sessions WHERE user_id = 7".query[Int].unique.transact(backend.xa), 2)
      _ <- assertIO(sql"SELECT count(*) FROM oauth_sessions WHERE user_id = 5".query[Int].unique.transact(backend.xa), 1)
    yield ()

  scenario("batch user loading isolates corrupt optional fields and ignores unknown capability names"): backend =>
    import ru.tpu.project.core.domain.user.roles.UserCapability
    import ru.tpu.project.core.domain.common.strings.*
    val repo = backend.modules.userRepo
    val interests = "Разработка программного обеспечения. " * 4
    for
      _ <- sql"""UPDATE users SET patronym = 'Иванович', interests = $interests,
        profile_picture = 'https://example.org/picture.svg',
        messenger_vk = 'ivan', messenger_element = '@ivan:example.org',
        excluded_capabilities = ARRAY['CanApplyOnProjectRoles','OldCapability'] WHERE user_id = 2""".update.run.transact(backend.xa)
      _ <- sql"""UPDATE users SET patronym = '', interests = 'x', messenger_vk = '',
        messenger_element = '', portfolio_link = 'not-a-link' WHERE user_id = 5""".update.run.transact(backend.xa)
      batch <- repo.findMany(List(UserId(2), UserId(5), UserId(999))).value.rethrow.map(_.map(u => u.userId.value -> u).toMap)
      _ = assertEquals(batch.keySet, Set(2, 5))
      _ = assertEquals(batch(2).meta.patronym.map(_.value), Some("Иванович"))
      _ = assertEquals(batch(2).meta.interests.map(_.value), Some(interests))
      _ = assertEquals(batch(2).meta.messengers.vk.map(_.value), Some("ivan"))
      _ = assertEquals(batch(2).meta.messengers.element.map(_.value), Some("@ivan:example.org"))
      _ = assertEquals(batch(2).profilePicture.map(_.value), Some("https://example.org/picture.svg"))
      _ = assertEquals(batch(2).capabilities, batch(5).capabilities - UserCapability.CanApplyOnProjectRoles)
      _ = assertEquals(batch(5).meta.patronym, None)
      _ = assertEquals(batch(5).meta.interests, None)
      _ = assertEquals(batch(5).meta.messengers.vk, None)
      _ = assertEquals(batch(5).meta.messengers.element, None)
      _ = assertEquals(batch(5).meta.portfolioLink, None)
      _ <- assertIO(repo.findMany(List(UserId(999))).value.rethrow, List.empty)
    yield ()

  scenario("an unrecognised role from another schema version neither adds privileges nor hides known roles"): backend =>
    import backend.xa
    val repo = backend.modules.userRepo
    val id = UserId(2)
    val install = sql"""INSERT INTO user_roles_catalog (role_name) VALUES ('FutureRole')
                       RETURNING role_id""".query[Int].unique.transact(xa)
    install.bracket { roleId =>
      for
        before <- repo.find(id).value.rethrow.map(_.get)
        _ <- sql"INSERT INTO user_roles (user_id, role_id) VALUES ($id, $roleId)".update.run.transact(xa)
        after <- repo.find(id).value.rethrow.map(_.get)
      yield
        assertEquals(after.roles, before.roles)
        assertEquals(after.capabilities, before.capabilities)
    }(roleId => sql"DELETE FROM user_roles_catalog WHERE role_id = $roleId".update.run.transact(xa).void)

  scenario("legacy fields that fit PostgreSQL but exceed the JVM length limit do not break a batch of profiles"): backend =>
    import ru.tpu.project.core.domain.common.strings.*
    import ru.tpu.project.core.domain.user.roles.student.Student
    val repo = backend.modules.userRepo
    // PostgreSQL counts Unicode characters while String.length counts UTF-16 code units.
    val symbol = "🚀"
    for
      other <- repo.find(UserId(5)).value.rethrow.map(_.get)
      _ <- sql"""UPDATE users SET first_name = '', last_name = '', messenger_telegram = '',
            bio = repeat($symbol, 256), profile_picture = repeat($symbol, 1024)
            WHERE user_id = 2""".update.run.transact(backend.xa)
      _ <- sql"""UPDATE user_student_details SET study_group = repeat($symbol, 32)
            WHERE user_id = 2""".update.run.transact(backend.xa)
      users <- repo.findMany(List(UserId(2), UserId(5))).value.rethrow.map(_.map(user => user.userId.value -> user).toMap)
    yield
      val recovered = users(2)
      assert(recovered.meta.firstName.value.nonEmpty && recovered.meta.lastName.value.nonEmpty)
      assertEquals(recovered.meta.bio.value, "")
      assertEquals(recovered.meta.messengers.telegram, None)
      assertEquals(recovered.profilePicture, None)
      assertEquals(recovered.roles.collectFirst { case s: Student => s.meta.group.value }, Some(""))
      assertEquals(users(5), other)

  scenario("empty vector lookups and an empty hours batch leave the database unchanged"): backend =>
    import ru.tpu.project.core.algebra.repository.sprint.HoursSubmitOutcome
    val hours = SprintStudentHoursDoobie.impl(backend.xa)
    val sprint = Sprint.calculateDefaultSprints(YearMonth.of(2028, 2)).toOption.get._1
    val id = ProjectId.unsafe("noRecord")
    for
      _ <- assertIO(backend.modules.userRepo.findVectors(Nil).value.rethrow, List.empty)
      _ <- assertIO(backend.modules.projectRepo.findVectors(Nil).value.rethrow, List.empty)
      _ <- assertIO(hours.hasUngradedPastSprints(id, sprint.startDate, sprint.endDate, Nil, sprint.endDate.plusDays(10)).value, Right(false))
      _ <- assertIO(hours.submitHoursBatch(sprint.sprintId, id, Nil, Instant.EPOCH).value, Right(HoursSubmitOutcome.Applied))
      _ <- assertIO(sql"SELECT count(*) FROM sprint_student_hours".query[Int].unique.transact(backend.xa), 0)
    yield ()

  scenario("unconfigured and unrecognised moderation modes default to KPP and an explicit mode can replace them"): backend =>
    import ru.tpu.project.core.domain.settings.ModerationMode
    val repo = SettingsDoobie.impl(backend.xa)
    val get = repo.getModerationMode.value.rethrow
    val reset = repo.setModerationMode(ModerationMode.KPP).value.rethrow
    val check =
      for
        _ <- sql"DELETE FROM system_settings WHERE key = 'moderation_mode'".update.run.transact(backend.xa)
        _ <- assertIO(get, ModerationMode.KPP)
        _ <- sql"INSERT INTO system_settings(key, value) VALUES ('moderation_mode', 'legacy')".update.run.transact(backend.xa)
        _ <- assertIO(get, ModerationMode.KPP)
        _ <- repo.setModerationMode(ModerationMode.Inspection).value.rethrow
        _ <- assertIO(get, ModerationMode.Inspection)
      yield ()
    check.guarantee(reset)
