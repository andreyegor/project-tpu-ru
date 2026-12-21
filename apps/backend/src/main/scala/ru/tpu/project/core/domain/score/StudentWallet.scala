package ru.tpu.project.core.domain.score

import io.circe.Decoder
import io.circe.Encoder
import io.circe.generic.semiauto.*
import sttp.tapir.Schema

import ru.tpu.project.core.domain.error.AppError
import ru.tpu.project.core.domain.error.ValidationError

case class StudentWallet private (
  disciplineTarget: ScoreAmount, // Сколько всего надо для зачета (тип или 55 если там зачёт, или 100 если дифф.зачёт/оценка)
  currentDisciplineScore: ScoreAmount, // Сколько уже набрано
  storeCurrency: ScoreAmount // Свободные баллы для будущего магазина
):

  def addEarnedHours(earned: ScoreAmount): StudentWallet =
    val remainingForDiscipline = disciplineTarget.value - currentDisciplineScore.value

    if (remainingForDiscipline > 0)
      val toDiscipline = Math.min(remainingForDiscipline, earned.value)
      val overflowToStore = earned.value - toDiscipline

      val newDisciplineScore = ScoreAmount.fromInt(currentDisciplineScore.value + toDiscipline).toOption.get
      val newStoreCurrency = ScoreAmount.fromInt(storeCurrency.value + overflowToStore).toOption.get

      this.copy(
        currentDisciplineScore = newDisciplineScore,
        storeCurrency = newStoreCurrency
      )
    else
      val newStoreCurrency = ScoreAmount.fromInt(storeCurrency.value + earned.value).toOption.get
      this.copy(storeCurrency = newStoreCurrency)

  // todo в будущем трата баллов
//  def spendInStore(cost: ScoreAmount): Either[AppError, StudentWallet] =
//    storeCurrency - cost match
//      case Right(newBalance) => Right(this.copy(storeCurrency = newBalance))
//      case Left(_) => Left(ValidationError.Invalid("INSUFFICIENT_FUNDS", "Недостаточно валюты магазина для покупки"))

object StudentWallet:
  def create(
    disciplineTarget: ScoreAmount,
    currentDisciplineScore: ScoreAmount,
    storeCurrency: ScoreAmount
  ): Either[AppError, StudentWallet] =
    if currentDisciplineScore.value <= disciplineTarget.value then
      Right(new StudentWallet(disciplineTarget, currentDisciplineScore, storeCurrency))
    else
      Left(ValidationError.Invalid("INVALID_WALLET_SCORES", "Текущие баллы за дисциплину не могут превышать целевые"))

  given Encoder[StudentWallet] = deriveEncoder[StudentWallet]
  given Decoder[StudentWallet] = deriveDecoder[StudentWallet]
  given Schema[StudentWallet] = Schema.derived[StudentWallet]
