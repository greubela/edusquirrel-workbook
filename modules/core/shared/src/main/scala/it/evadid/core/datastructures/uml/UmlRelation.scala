package it.evadid.core.datastructures.uml

final case class UmlRelation(from: String, to: String, kind: UmlRelation.Kind,
    role: Option[String] = None, many: Boolean = false) derives upickle.default.ReadWriter

object UmlRelation {
  enum Kind derives upickle.default.ReadWriter {
    @upickle.implicits.key("Inheritance")
    case Inheritance
    @upickle.implicits.key("Realization")
    case Realization
    @upickle.implicits.key("Association")
    case Association
  }
}
