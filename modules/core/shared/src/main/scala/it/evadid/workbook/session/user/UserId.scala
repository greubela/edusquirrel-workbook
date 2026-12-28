package it.evadid.workbook.session.user

import upickle.default.ReadWriter

/** The id of an account (`User.id`): whose answers a history holds and whose records a request may touch. Saved as
  * its text.
  */
opaque type UserId = String

object UserId {
  def apply(text: String): UserId = text

  extension (id: UserId) def text: String = id

  given ReadWriter[UserId] = summon[ReadWriter[String]]

  given Ordering[UserId] = Ordering.String
}
