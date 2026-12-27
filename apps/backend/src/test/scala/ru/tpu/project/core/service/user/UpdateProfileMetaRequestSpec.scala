package ru.tpu.project.core.service.user

import io.circe.parser.decode
import io.circe.syntax.*

class UpdateProfileMetaRequestSpec extends munit.FunSuite:
  private def patch(json: String) =
    decode[UpdateProfileMetaRequest](json).fold(e => fail(e.getMessage), identity)

  test("null clears only the supplied field, including after encoding"):
    val contact = patch("""{"messengers":{"telegram":null}}""")
    assertEquals(contact.messengers.get.telegram, Some(None))
    assertEquals(contact.portfolioLink, None)
    assertEquals(patch(contact.asJson.noSpaces), contact)

    val portfolio = patch("""{"portfolioLink":null,"messengers":{"vk":"@vk"}}""")
    assertEquals(portfolio.portfolioLink, Some(None))
    assertEquals(portfolio.messengers.get.telegram, None)
    assertEquals(patch(portfolio.asJson.noSpaces), portfolio)

  test("valid strings replace both fields"):
    val req = patch("""{"portfolioLink":"https://example.org","messengers":{"telegram":"@new"}}""")
    assertEquals(req.portfolioLink.flatten.map(_.value), Some("https://example.org"))
    assertEquals(req.messengers.get.telegram.flatten.map(_.value), Some("@new"))

  test("invalid values fail instead of clearing"):
    List("""{"messengers":{"telegram":""}}""", """{"portfolioLink":""}""", """{"portfolioLink":42}""").foreach: json =>
      assert(decode[UpdateProfileMetaRequest](json).isLeft)
