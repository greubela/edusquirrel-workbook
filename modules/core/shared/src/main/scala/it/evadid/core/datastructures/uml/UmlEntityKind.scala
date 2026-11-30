package it.evadid.core.datastructures.uml

enum UmlEntityKind derives upickle.default.ReadWriter {
  @upickle.implicits.key("Class")
  case Class
  @upickle.implicits.key("Attribute")
  case Attribute
  @upickle.implicits.key("Function")
  case Function
}
