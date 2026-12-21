package ru.tpu.project.infra.repository

import com.pgvector.PGvector
import doobie.*
import org.postgresql.util.PGobject

opaque type PgVector = Array[Double]

object PgVector:
  def apply(arr: Array[Double]): PgVector = arr
  extension (v: PgVector) def toArray: Array[Double] = v

  given Meta[PgVector] =
    Meta.Advanced.other[PGobject]("vector").timap[PgVector](pgObj => PgVector(new PGvector(pgObj.getValue).toArray.map(_.toDouble)))(arr =>
      val obj = new PGobject()
      obj.setType("vector")
      obj.setValue(new PGvector(arr.toArray.map(_.toFloat)).toString)
      obj
    )
