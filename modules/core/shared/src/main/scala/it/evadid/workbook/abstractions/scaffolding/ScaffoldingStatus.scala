package it.evadid.workbook.abstractions.scaffolding

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.distribution.command.SerializedException
import upickle.default.*
import upickle.implicits.key

sealed trait ScaffoldingStatus derives ReadWriter {

  def isError: Boolean = false
}

object ScaffoldingStatus {

  @key("ScaffoldingFeedback")
  case class ScaffoldingFeedback(feedback: LanguageMap[HumanLanguage]) extends ScaffoldingStatus derives ReadWriter

  /** Saved errors keep only the message (with its causes'), never a stack trace. */
  @key("ScaffoldingError")
  case class ScaffoldingError(message: String) extends ScaffoldingStatus derives ReadWriter {
    override def isError: Boolean = true
  }

  object ScaffoldingError {
    def apply(error: Throwable): ScaffoldingError = ScaffoldingError(SerializedException.messageOf(error))
  }

  @key("ScaffoldingRequestedButNotFinished")
  case class ScaffoldingRequestedButNotFinished() extends ScaffoldingStatus derives ReadWriter
}