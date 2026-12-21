package ru.tpu.project.core.algebra.repository.score

import cats.data.EitherT

import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.score.ScoreTransaction
import ru.tpu.project.core.domain.score.StudentWallet
import ru.tpu.project.core.domain.user.UserId

trait StudentWalletRepository[F[_]]:
  def findWallet(studentId: UserId): EitherT[F, RepositoryError, StudentWallet]
  def saveWallet(studentId: UserId, wallet: StudentWallet): EitherT[F, RepositoryError, Unit]
  def addTransaction(transaction: ScoreTransaction): EitherT[F, RepositoryError, Unit]
