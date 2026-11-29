package it.evadid.workbook.sync

import scala.concurrent.Future

/** Runtime reset state shared by the sync control and its UI; never persisted. A successful reset returns to `Idle`. */
enum SyncResetState {
  case Idle
  case Running(completion: Future[Unit])
  case Failed(cause: Throwable)
}
