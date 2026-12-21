package ru.tpu.project.core.service.score

import cats.data.EitherT
import cats.effect.Async
import cats.syntax.all.*

import ru.tpu.project.core.algebra.repository.score.StudentWalletRepository
import ru.tpu.project.core.algebra.repository.user.UserRepository
import ru.tpu.project.core.domain.error.AccessError
import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.RepositoryError
import ru.tpu.project.core.domain.user.UserId
import ru.tpu.project.core.domain.user.roles.UserCapability

trait ScoreService[F[_]]:
  def getStudentScore(
    targetUserId: UserId,
    currentUserId: UserId
  ): EitherT[F, AppError, StudentScoreResponse]

object ScoreService:

  def impl[F[_]: Async](
    walletRepo: StudentWalletRepository[F],
    userRepo: UserRepository[F]
  ): ScoreService[F] = new ScoreService[F]:

    override def getStudentScore(
      targetUserId: UserId,
      currentUserId: UserId
    ): EitherT[F, AppError, StudentScoreResponse] =
      for {
        currentUser <- userRepo.find(currentUserId).leftWiden[AppError].flatMap { opt =>
          EitherT.fromOption[F](opt, RepositoryError.NotFound("USER_NOT_FOUND", s"User $currentUserId not found"): AppError)
        }

        canView = currentUserId == targetUserId || currentUser.capabilities.contains(UserCapability.CanViewAnyUserScores)
        _ <- EitherT.cond[F](
          canView,
          (),
          AccessError.Forbidden("FORBIDDEN", "You can only view your own score"): AppError
        )

        _ <-
          if currentUserId == targetUserId then EitherT.pure[F, AppError](())
          else
            userRepo.find(targetUserId).leftWiden[AppError].flatMap { opt =>
              EitherT.fromOption[F](opt, RepositoryError.NotFound("USER_NOT_FOUND", s"User $targetUserId not found"): AppError).void
            }

        wallet <- walletRepo.findWallet(targetUserId).leftWiden[AppError]
        totalScore = wallet.currentDisciplineScore.value + wallet.storeCurrency.value
      } yield StudentScoreResponse(targetUserId, totalScore)
