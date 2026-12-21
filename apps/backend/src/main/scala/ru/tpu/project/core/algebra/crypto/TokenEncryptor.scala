package ru.tpu.project.core.algebra.crypto

import ru.tpu.project.core.domain.uniapi.oauth.EncryptedOAuthRefreshToken
import ru.tpu.project.core.domain.uniapi.oauth.OAuthRefreshToken

trait TokenEncryptor:
  def encrypt(token: OAuthRefreshToken): EncryptedOAuthRefreshToken
  def decrypt(encryptedToken: EncryptedOAuthRefreshToken): OAuthRefreshToken
