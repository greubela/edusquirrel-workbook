package it.evadid.core.datastructures.storage

import it.evadid.core.util.error.SerializedException

sealed trait CacheElementStatus

object CacheElementStatus {
  case class PRESENT() extends CacheElementStatus

  case class DELETED() extends CacheElementStatus

  case class STARTED() extends CacheElementStatus

  case class FAILED(err: SerializedException) extends CacheElementStatus

  case class UNKNOWN() extends CacheElementStatus
}
