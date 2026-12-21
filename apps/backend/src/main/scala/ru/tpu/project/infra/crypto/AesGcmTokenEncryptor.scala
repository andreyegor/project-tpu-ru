package ru.tpu.project.infra.crypto

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64

import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

import ru.tpu.project.core.algebra.crypto.TokenEncryptor
import ru.tpu.project.core.domain.uniapi.oauth.EncryptedOAuthRefreshToken
import ru.tpu.project.core.domain.uniapi.oauth.OAuthRefreshToken

object AesGcmTokenEncryptor:
  private val ALGORITHM = "AES"
  private val CIPHER_ALGORITHM = "AES/GCM/NoPadding"
  private val TAG_LENGTH_BITS = 128
  private val IV_LENGTH_BYTES = 12
  private val KEY_LENGTH_BITS = 256

  def impl(secretKey: String): TokenEncryptor = new TokenEncryptor:
    private val key: SecretKey =
      try
        val decodedKey = Base64.getDecoder.decode(secretKey)
        new SecretKeySpec(decodedKey, 0, decodedKey.length, ALGORITHM)
      catch
        case e: IllegalArgumentException =>
          throw new IllegalArgumentException(
            s"Invalid TOKENS_ENCRYPTION_KEY: must be a valid Base64-encoded string. " +
              s"Generate a new key using: AesGcmTokenEncryptor.generate()",
            e
          )

    override def encrypt(token: OAuthRefreshToken): EncryptedOAuthRefreshToken =
      val cipher = Cipher.getInstance(CIPHER_ALGORITHM)
      val random = new SecureRandom()
      val iv = new Array[Byte](IV_LENGTH_BYTES)
      random.nextBytes(iv)

      val gcmSpec = new GCMParameterSpec(TAG_LENGTH_BITS, iv)
      cipher.init(Cipher.ENCRYPT_MODE, key, gcmSpec)

      val tokenBytes = token.value.getBytes(StandardCharsets.UTF_8)
      val cipherText = cipher.doFinal(tokenBytes)

      val byteBuffer = ByteBuffer.allocate(iv.length + cipherText.length)
      byteBuffer.put(iv)
      byteBuffer.put(cipherText)

      EncryptedOAuthRefreshToken(Base64.getEncoder.encodeToString(byteBuffer.array()))

    override def decrypt(encryptedToken: EncryptedOAuthRefreshToken): OAuthRefreshToken =
      val cipher = Cipher.getInstance(CIPHER_ALGORITHM)
      val byteBuffer = ByteBuffer.wrap(Base64.getDecoder.decode(encryptedToken.value))

      val iv = new Array[Byte](IV_LENGTH_BYTES)
      byteBuffer.get(iv)

      val cipherText = new Array[Byte](byteBuffer.remaining())
      byteBuffer.get(cipherText)

      val gcmSpec = new GCMParameterSpec(TAG_LENGTH_BITS, iv)
      cipher.init(Cipher.DECRYPT_MODE, key, gcmSpec)

      val plainText = cipher.doFinal(cipherText)
      OAuthRefreshToken(new String(plainText, StandardCharsets.UTF_8))

  def generate(): String =
    val keyGen = KeyGenerator.getInstance(ALGORITHM)
    keyGen.init(KEY_LENGTH_BITS)
    val key = keyGen.generateKey()
    Base64.getEncoder.encodeToString(key.getEncoded)
