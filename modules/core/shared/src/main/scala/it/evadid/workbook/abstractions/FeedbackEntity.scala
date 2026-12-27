package it.evadid.workbook.abstractions

import it.evadid.workbook.session.user.User
import upickle.default.*
import upickle.implicits.key

sealed trait FeedbackEntity derives ReadWriter {
}

object FeedbackEntity {
  @key("HumanEntity")
  case class HumanEntity(user: User) extends FeedbackEntity derives upickle.default.ReadWriter

  @key("LlmEntity")
  case object LlmEntity extends FeedbackEntity

  @key("TestEntity")
  case object TestEntity extends FeedbackEntity

  @key("SystemEntity")
  case object SystemEntity extends FeedbackEntity

  /** The workbook's author, whose texts are shown as written ([[it.evadid.workbook.abstractions.scaffolding.HintCardScaffolder]]). */
  @key("AuthoredEntity")
  case object AuthoredEntity extends FeedbackEntity

}