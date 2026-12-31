package ru.tpu.project.core.algebra.client.search

import cats.data.EitherT
import sttp.tapir.Codec
import sttp.tapir.CodecFormat
import sttp.tapir.DecodeResult
import sttp.tapir.Schema

import ru.tpu.project.core.domain.error.ClientError
import ru.tpu.project.core.domain.project.Project
import ru.tpu.project.core.domain.project.ProjectId
import ru.tpu.project.core.domain.project.ProjectStatus
import ru.tpu.project.core.domain.project.ProjectType
import ru.tpu.project.core.domain.project.role.ProjectRoleTypeId
import ru.tpu.project.core.domain.project.tag.ProjectTagId
import ru.tpu.project.core.domain.user.UserId

enum SearchSort:
  case Relevance
  case CreatedAtAsc
  case CreatedAtDesc

object SearchSort:
  private def asString(s: SearchSort): String = s match
    case Relevance => "relevance"
    case CreatedAtAsc => "created_asc"
    case CreatedAtDesc => "created_desc"

  def fromString(s: String): Either[String, SearchSort] = s match
    case "relevance" => Right(Relevance)
    case "created_asc" => Right(CreatedAtAsc)
    case "created_desc" => Right(CreatedAtDesc)
    case other => Left(s"Unknown sort: $other")

  given Codec[String, SearchSort, CodecFormat.TextPlain] =
    Codec.string.mapDecode(s =>
      fromString(s) match
        case Right(v) => DecodeResult.Value(v)
        case Left(e) => DecodeResult.Mismatch(s, e)
    )(asString)

  given Schema[SearchSort] = Schema.string

case class ProjectSearchQuery(
  q: String,
  projectTypes: List[ProjectType],
  statuses: List[ProjectStatus],
  tagIds: List[ProjectTagId],
  roleTypeIds: List[ProjectRoleTypeId],
  userIds: List[UserId],
  managerIds: List[UserId],
  sort: SearchSort,
  offset: Int,
  limit: Int,
  onlyApplied: Boolean
):
  def usePersonalization: Boolean = sort == SearchSort.Relevance && q.isBlank

  def exactIdCandidate(appliedProjectIds: List[ProjectId]): Option[ProjectId] =
    ProjectId.fromString(q.trim).filter(id => !onlyApplied || appliedProjectIds.contains(id))

case class ProjectSearchResult(
  ids: List[ProjectId],
  total: Long
)

trait ProjectSearchClient[F[_]]:
  def setupIndex: F[Unit]
  def index(project: Project): EitherT[F, ClientError, Unit]
  def indexMany(projects: List[Project], vectors: Map[ProjectId, Array[Double]] = Map.empty): EitherT[F, ClientError, Unit]
  def delete(id: ProjectId): EitherT[F, ClientError, Unit]
  def search(query: ProjectSearchQuery, userVector: Option[Array[Double]] = None, restrictToIds: List[ProjectId] = List.empty): EitherT[F, ClientError, ProjectSearchResult]
  def getIndexStats: EitherT[F, ClientError, IndexStats]
  def getAllIds: EitherT[F, ClientError, List[ProjectId]]

case class IndexStats(
  numberOfDocuments: Long,
  lastUpdate: Option[String]
)
