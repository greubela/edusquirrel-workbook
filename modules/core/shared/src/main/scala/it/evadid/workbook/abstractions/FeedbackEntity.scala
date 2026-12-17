package it.evadid.workbook.abstractions

import it.evadid.core.datastructures.user.User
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

}