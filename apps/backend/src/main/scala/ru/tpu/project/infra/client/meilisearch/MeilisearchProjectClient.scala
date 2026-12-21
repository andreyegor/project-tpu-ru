package ru.tpu.project.infra.client.meilisearch

import cats.data.EitherT
import cats.effect.Async
import cats.syntax.all.*
import io.circe.*
import io.circe.generic.semiauto.*
import io.circe.syntax.*

import ru.tpu.project.core.algebra.client.search.IndexStats
import ru.tpu.project.core.algebra.client.search.ProjectSearchClient
import ru.tpu.project.core.algebra.client.search.ProjectSearchQuery
import ru.tpu.project.core.algebra.client.search.ProjectSearchResult
import ru.tpu.project.core.algebra.client.search.SearchSort
import ru.tpu.project.core.domain.error.ClientError
import ru.tpu.project.core.domain.project.*
import ru.tpu.project.core.domain.project.ProjectId

object MeilisearchProjectClient:

  private case class MeiliStats(numberOfDocuments: Long, lastUpdate: Option[String])
  private object MeiliStats:
    given Decoder[MeiliStats] = deriveDecoder

  private case class ProjectDocument(
    id: String,
    projectType: String,
    status: String,
    tagIds: List[String],
    tagNames: List[String],
    roleTypeIds: List[String],
    userIds: List[Int],
    managerId: Int,
    createdAt: Long,
    title: String,
    description: String,
    prerequisites: Option[String],
    projectGoal: Option[String],
    keyFunctionality: List[String],
    audience: List[String],
    functional: List[String],
    problemStatement: Option[String],
    productVision: Option[String],
    businessGoal: Option[String],
    nonFunctional: List[String],
    businessMetrics: List[String],
    projectPlan: List[String]
  )

  private object ProjectDocument:
    given Encoder[ProjectDocument] = deriveEncoder

    private def audienceTexts(segs: List[AudienceSegment]): List[String] =
      segs.flatMap(a => List(a.title.value, a.description.value))

    def toJson(p: Project, vector: Option[Array[Double]]): Json =
      val base = from(p).asJson
      vector.fold(base)(v =>
        base.mapObject(_.add("_vectors", Json.obj("default" -> v.toList.asJson)))
      )

    def from(p: Project): ProjectDocument =
      val tagIds = (p.primaryTag :: p.tags.toList).map(_.tagId.value)
      val tagNames = (p.primaryTag :: p.tags.toList).map(_.tagName.value)
      val roleTypeIds = p.roles.toList.map(_.roleType.id.value)
      val userIds = p.roles.toList.flatMap(_.places.toList).map(_.value)
      val managerId = p.ownerId.value
      p match
        case s: StudyProject => ProjectDocument(
            id = s.id.value, status = s.status.toString,
            projectType = ProjectType.Study.toString(),
            tagIds = tagIds, tagNames = tagNames, roleTypeIds = roleTypeIds,
            userIds = userIds, managerId = managerId,
            createdAt = s.createdAt.toEpochMilli,
            title = s.meta.title.value, description = s.meta.description.value,
            prerequisites = Some(s.prdMeta.prerequisites.value),
            projectGoal = Some(s.prdMeta.projectGoal.value),
            keyFunctionality = s.prdMeta.keyFunctionality.value.map(_.value),
            audience = List.empty, functional = List.empty, problemStatement = None,
            productVision = None, businessGoal = None,
            nonFunctional = List.empty, businessMetrics = List.empty, projectPlan = List.empty
          )
        case c: CaseProject => ProjectDocument(
            id = c.id.value, status = c.status.toString,
            projectType = ProjectType.Case.toString,
            tagIds = tagIds, tagNames = tagNames, roleTypeIds = roleTypeIds,
            userIds = userIds, managerId = managerId,
            createdAt = c.createdAt.toEpochMilli,
            title = c.meta.title.value, description = c.meta.description.value,
            prerequisites = Some(c.prdMeta.prerequisites.value),
            projectGoal = Some(c.prdMeta.projectGoal.value),
            keyFunctionality = List.empty,
            audience = audienceTexts(c.prdMeta.audience.value),
            functional = c.prdMeta.functional.map(_.value),
            problemStatement = Some(c.prdMeta.problemStatement.value),
            productVision = None, businessGoal = None,
            nonFunctional = List.empty, businessMetrics = List.empty, projectPlan = List.empty
          )
        case r: RealProject => ProjectDocument(
            id = r.id.value, status = r.status.toString,
            projectType = ProjectType.Real.toString,
            tagIds = tagIds, tagNames = tagNames, roleTypeIds = roleTypeIds,
            userIds = userIds, managerId = managerId,
            createdAt = r.createdAt.toEpochMilli,
            title = r.meta.title.value, description = r.meta.description.value,
            prerequisites = None,
            projectGoal = Some(r.prdMeta.projectGoal.value),
            keyFunctionality = List.empty,
            audience = audienceTexts(r.prdMeta.audience.value),
            functional = r.prdMeta.functional.map(_.value),
            problemStatement = None,
            productVision = Some(r.prdMeta.productVision.value),
            businessGoal = Some(r.prdMeta.businessGoal.value),
            nonFunctional = r.prdMeta.nonFunctional.map(_.value),
            businessMetrics = r.prdMeta.businessMetrics.map(_.value),
            projectPlan = r.prdMeta.projectPlan.map(_.value)
          )

  private case class SearchHit(id: String)
  private object SearchHit:
    given Decoder[SearchHit] = deriveDecoder

  private case class MeiliSearchResponse(hits: List[SearchHit], estimatedTotalHits: Long)
  private object MeiliSearchResponse:
    given Decoder[MeiliSearchResponse] = deriveDecoder

  private case class DocumentId(id: String)
  private object DocumentId:
    given Decoder[DocumentId] = deriveDecoder

  private case class DocumentsResponse(results: List[DocumentId], total: Long)
  private object DocumentsResponse:
    given Decoder[DocumentsResponse] = deriveDecoder

  private case class HybridConfig(semanticRatio: Double, embedder: String)
  private object HybridConfig:
    given Encoder[HybridConfig] = deriveEncoder

  private case class MeiliSearchRequest(
    q: String,
    filter: Option[String],
    sort: List[String],
    offset: Int,
    limit: Int,
    attributesToRetrieve: List[String],
    vector: Option[List[Double]],
    hybrid: Option[HybridConfig]
  )
  private object MeiliSearchRequest:
    given Encoder[MeiliSearchRequest] = deriveEncoder

  private case class EmbedderConfig(source: String, dimensions: Int)
  private object EmbedderConfig:
    given Encoder[EmbedderConfig] = deriveEncoder

  private case class MeiliSettings(
    filterableAttributes: List[String],
    sortableAttributes: List[String],
    searchableAttributes: List[String],
    embedders: Map[String, EmbedderConfig]
  )
  private object MeiliSettings:
    given Encoder[MeiliSettings] = deriveEncoder

  private val VectorDimensions = 312
  private val EmbedderName = "default"

  private val settings = MeiliSettings(
    filterableAttributes = List("id", "status", "tagIds", "roleTypeIds", "userIds", "managerId", "projectType"),
    sortableAttributes = List("createdAt"),
    searchableAttributes = List(
      "title", "description", "tagNames",
      "prerequisites", "projectGoal", "keyFunctionality",
      "audience", "functional", "problemStatement",
      "productVision", "businessGoal", "nonFunctional", "businessMetrics", "projectPlan"
    ),
    embedders = Map(EmbedderName -> EmbedderConfig("userProvided", VectorDimensions))
  )

  def impl[F[_]: Async](
    raw: MeilisearchRawClient[F],
    indexName: String
  ): ProjectSearchClient[F] = new ProjectSearchClient[F]:

    override def setupIndex: F[Unit] =
      raw.patchSettings(indexName, settings.asJson)

    override def index(project: Project): EitherT[F, ClientError, Unit] =
      raw.postDocuments(indexName, List(ProjectDocument.toJson(project, None)).asJson, Some("id"))

    override def indexMany(projects: List[Project], vectors: Map[ProjectId, Array[Double]] = Map.empty): EitherT[F, ClientError, Unit] =
      if projects.isEmpty then EitherT.pure(())
      else raw.postDocuments(indexName, projects.map(p => ProjectDocument.toJson(p, vectors.get(p.id))).asJson, Some("id"))

    override def delete(id: ProjectId): EitherT[F, ClientError, Unit] =
      raw.deleteDocument(indexName, id.value)

    override def search(query: ProjectSearchQuery, userVector: Option[Array[Double]] = None, restrictToIds: List[ProjectId] = List.empty): EitherT[F, ClientError, ProjectSearchResult] =
      val hybrid = userVector.map(_ => HybridConfig(semanticRatio = 0.5, embedder = EmbedderName))
      val body = MeiliSearchRequest(
        q = query.q,
        filter = buildFilter(query, restrictToIds),
        sort = buildSort(query.sort),
        offset = query.offset,
        limit = query.limit,
        attributesToRetrieve = List("id"),
        vector = userVector.map(_.toList),
        hybrid = hybrid
      )
      raw.search(indexName, body.asJson).flatMap { json =>
        EitherT.fromEither[F](
          json.as[MeiliSearchResponse]
            .leftMap(e => ClientError.InvalidJson("MEILI_INVALID_JSON", e.getMessage))
            .map(r =>
              ProjectSearchResult(
                ids = r.hits.map(h => ProjectId.unsafe(h.id)),
                total = r.estimatedTotalHits
              )
            )
        )
      }

    override def getIndexStats: EitherT[F, ClientError, IndexStats] =
      raw.getStats(indexName).flatMap { json =>
        EitherT.fromEither[F](
          json.as[MeiliStats]
            .leftMap(e => ClientError.InvalidJson("MEILI_INVALID_JSON", e.getMessage))
            .map(s => IndexStats(s.numberOfDocuments, s.lastUpdate))
        )
      }

    override def getAllIds: EitherT[F, ClientError, List[ProjectId]] =
      val pageSize = 1000

      def fetchPage(offset: Int): EitherT[F, ClientError, DocumentsResponse] =
        raw.getDocuments(indexName, offset, pageSize, List("id")).flatMap { json =>
          EitherT.fromEither[F](
            json.as[DocumentsResponse]
              .leftMap(e => ClientError.InvalidJson("MEILI_INVALID_JSON", e.getMessage))
          )
        }

      def loop(offset: Int, acc: List[ProjectId]): EitherT[F, ClientError, List[ProjectId]] =
        fetchPage(offset).flatMap { page =>
          val nextAcc = acc ++ page.results.map(d => ProjectId.unsafe(d.id))
          if page.results.sizeIs < pageSize then EitherT.pure(nextAcc)
          else loop(offset + pageSize, nextAcc)
        }

      loop(0, List.empty)

    private def buildFilter(query: ProjectSearchQuery, restrictToIds: List[ProjectId]): Option[String] =
      val parts = List.concat(
        Option.when(restrictToIds.nonEmpty) {
          val vals = restrictToIds.map(id => s""""${id.value}"""").mkString(", ")
          s"id IN [$vals]"
        }.toList,
        Option.when(query.statuses.nonEmpty) {
          val vals = query.statuses.map(s => s""""${s.toString}"""").mkString(", ")
          s"status IN [$vals]"
        }.toList,
        Option.when(query.tagIds.nonEmpty) {
          val vals = query.tagIds.map(t => s""""${t.value}"""").mkString(", ")
          s"tagIds IN [$vals]"
        }.toList,
        Option.when(query.roleTypeIds.nonEmpty) {
          val vals = query.roleTypeIds.map(r => s""""${r.value}"""").mkString(", ")
          s"roleTypeIds IN [$vals]"
        }.toList,
        Option.when(query.userIds.nonEmpty) {
          val vals = query.userIds.map(u => u.value.toString).mkString(", ")
          s"userIds IN [$vals]"
        }.toList,
        Option.when(query.managerIds.nonEmpty) {
          val vals = query.managerIds.map(m => m.value.toString).mkString(", ")
          s"managerId IN [$vals]"
        }.toList,
        Option.when(query.projectTypes.nonEmpty) {
          val vals = query.projectTypes.map(t => t.toString).mkString(", ")
          s"projectType IN [$vals]"
        }.toList
      )
      Option.when(parts.nonEmpty)(parts.mkString(" AND "))

    private def buildSort(sort: SearchSort): List[String] = sort match
      case SearchSort.Relevance => List.empty
      case SearchSort.CreatedAtAsc => List("createdAt:asc")
      case SearchSort.CreatedAtDesc => List("createdAt:desc")
