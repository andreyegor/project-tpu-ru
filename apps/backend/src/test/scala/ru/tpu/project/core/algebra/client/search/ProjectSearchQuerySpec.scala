package ru.tpu.project.core.algebra.client.search

import ru.tpu.project.core.domain.project.ProjectId

class ProjectSearchQuerySpec extends munit.FunSuite:
  private val catalog = ProjectSearchQuery(
    q = "",
    projectTypes = Nil,
    statuses = Nil,
    tagIds = Nil,
    roleTypeIds = Nil,
    userIds = Nil,
    managerIds = Nil,
    sort = SearchSort.Relevance,
    offset = 0,
    limit = 20,
    onlyApplied = false
  )

  test("Text search excludes recommendations for every sort order"):
    for
      sort <- SearchSort.values
      text <- List("z" * 22, " Умная порция ")
    do assert(!catalog.copy(q = text, sort = sort).usePersonalization)

  test("Only relevance sorting without search terms allows recommendations"):
    assert(catalog.usePersonalization)
    assert(catalog.copy(q = "  ").usePersonalization)
    assert(!catalog.copy(sort = SearchSort.CreatedAtAsc).usePersonalization)
    assert(!catalog.copy(sort = SearchSort.CreatedAtDesc).usePersonalization)

  test("ID lookup requires a full ID and respects the applied projects filter"):
    val id = ProjectId.unsafe("y4LZHC84")
    val query = catalog.copy(q = " y4LZHC84 ")
    assertEquals(query.exactIdCandidate(Nil), Some(id))
    assertEquals(query.copy(q = "y4LZ").exactIdCandidate(Nil), None)
    val applied = query.copy(onlyApplied = true)
    assertEquals(applied.exactIdCandidate(List(ProjectId.unsafe("GICejsH1"))), None)
    assertEquals(applied.exactIdCandidate(List(id)), Some(id))
