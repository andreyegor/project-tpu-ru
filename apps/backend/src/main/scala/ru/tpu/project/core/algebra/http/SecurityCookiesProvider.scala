package ru.tpu.project.core.algebra.http

import org.http4s.Request
import org.http4s.ResponseCookie

import ru.tpu.project.core.domain.session.SessionAccessToken
import ru.tpu.project.core.domain.session.SessionRefreshToken

trait SecurityCookiesProvider:
  def createAccessCookie(token: SessionAccessToken): ResponseCookie
  def createRefreshCookie(token: SessionRefreshToken): ResponseCookie
  def findAccessCookie(request: Request[?]): Option[SessionAccessToken]
  def findRefreshCookie(request: Request[?]): Option[SessionRefreshToken]
  def deleteAccesCookie: ResponseCookie
  def deleteRefreshCookie: ResponseCookie
