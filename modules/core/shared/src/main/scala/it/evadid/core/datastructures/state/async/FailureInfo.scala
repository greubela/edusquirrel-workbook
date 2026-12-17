package it.evadid.core.datastructures.state.async

import it.evadid.distribution.command.SerializedException

case class FailureInfo[F](error: SerializedException, data: Option[F]) {
  def map[F2](func: F => F2): FailureInfo[F2] = FailureInfo(error, data.map(func))
}

object FailureInfo {
  def apply(msg: String): FailureInfo[Nothing] = FailureInfo(Exception(msg))

  def apply(err: Throwable): FailureInfo[Nothing] = FailureInfo(SerializedException(err), None)

  def apply[F](err: Throwable, data: F): FailureInfo[F] = FailureInfo(err, Some(data))

  def apply[F](err: Throwable, data: Option[F]): FailureInfo[F] = FailureInfo(SerializedException(err), data)

  def apply(error: SerializedException): FailureInfo[Nothing] = FailureInfo(error, None)
}

