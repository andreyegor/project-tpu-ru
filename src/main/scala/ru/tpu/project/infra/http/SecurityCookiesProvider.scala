package ru.tpu.project.infra.http

import org.http4s.Request
import org.http4s.ResponseCookie
import org.http4s.SameSite

import ru.tpu.project.core.algebra.http.SecurityCookiesProvider
import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.session.SessionRefreshToken

object SecurityCookiesProvider:
  def productionImpl(accessPath: Option[String], refreshPath: Option[String]): ru.tpu.project.core.algebra.http.SecurityCookiesProvider =
    new SecurityCookiesProvider:
      def createAccessCookie(token: SessionAccessToken): ResponseCookie =
        createSecureCookie(
          accessCookieName,
          token.value,
          accessPath,
          Some(60 * 60)
        )
      def createRefreshCookie(token: SessionRefreshToken): ResponseCookie =
        createSecureCookie(
          refreshCookieName,
          token.value,
          refreshPath,
          Some(31 * 24 * 60 * 60)
        )
      def findAccessCookie(request: Request[?]): Option[SessionAccessToken] =
        request.cookies
          .find(_.name == accessCookieName)
          .map(c => SessionAccessToken(c.content))
      def findRefreshCookie(request: Request[?]): Option[SessionRefreshToken] =
        request.cookies
          .find(_.name == refreshCookieName)
          .map(c => SessionRefreshToken(c.content))

      def deleteAccesCookie: ResponseCookie = createSecureCookie(
        accessCookieName,
        "",
        accessPath,
        Some(0)
      )

      def deleteRefreshCookie: ResponseCookie = createSecureCookie(
        refreshCookieName,
        "",
        refreshPath,
        Some(0)
      )

  def developmentImpl: ru.tpu.project.core.algebra.http.SecurityCookiesProvider = new SecurityCookiesProvider:
    def createAccessCookie(token: SessionAccessToken): ResponseCookie =
      createDevelopmentCookie(
        accessCookieName,
        token.value,
        Some("/"),
        Some(60 * 60)
      )
    def createRefreshCookie(token: SessionRefreshToken): ResponseCookie =
      createDevelopmentCookie(
        refreshCookieName,
        token.value,
        Some("/"),
        Some(31 * 24 * 60 * 60)
      )
    def findAccessCookie(request: Request[?]): Option[SessionAccessToken] =
      request.cookies
        .find(_.name == accessCookieName)
        .map(c => SessionAccessToken(c.content))
    def findRefreshCookie(request: Request[?]): Option[SessionRefreshToken] =
      request.cookies
        .find(_.name == refreshCookieName)
        .map(c => SessionRefreshToken(c.content))

    def deleteAccesCookie: ResponseCookie =
      createDevelopmentCookie(
        accessCookieName,
        "",
        Some("/"),
        Some(0)
      )

    def deleteRefreshCookie: ResponseCookie =
      createDevelopmentCookie(
        refreshCookieName,
        "",
        Some("/"),
        Some(0)
      )
  private val accessCookieName = "accessToken"
  private val refreshCookieName = "refreshToken"
  private def createSecureCookie(
    name: String,
    value: String,
    path: Option[String],
    maxAgeSeconds: Option[Long]
  ): ResponseCookie =
    ResponseCookie(
      name = name,
      content = value,
      path = path,
      maxAge = maxAgeSeconds,
      httpOnly = true,
      secure = true,
      sameSite = Some(SameSite.None) // TODO to strict, temporary
    )
  private def createDevelopmentCookie(
    name: String,
    value: String,
    path: Option[String],
    maxAgeSeconds: Option[Long]
  ): ResponseCookie =
    ResponseCookie(
      name = name,
      content = value,
      path = path,
      maxAge = maxAgeSeconds,
      httpOnly = true,
      secure = false,
      sameSite = Some(SameSite.Lax)
    )
