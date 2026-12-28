package it.evadid.workbook.sync

import upickle.default.*

/** The application whose answers a history holds: the workbooks, or the feedback demo. Saved as `text`. */
enum Application(val text: String) {
  case Edusquirrel extends Application("edusquirrel")
  case UltrichDemo extends Application("ultrichDemo")
}

object Application {
  /** The application saved as `text`. */
  def of(text: String): Option[Application] = values.find(_.text == text)

  given ReadWriter[Application] = readwriter[String].bimap(_.text,
    text => of(text).getOrElse(throw IllegalArgumentException(s"Unknown application '$text'")))
}
