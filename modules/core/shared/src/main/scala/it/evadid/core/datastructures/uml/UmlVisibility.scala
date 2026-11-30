package it.evadid.core.datastructures.uml

enum UmlVisibility(val symbol: String) derives upickle.default.ReadWriter {
  @upickle.implicits.key("Public")
  case Public extends UmlVisibility("+")
  @upickle.implicits.key("Private")
  case Private extends UmlVisibility("-")
  @upickle.implicits.key("Protected")
  case Protected extends UmlVisibility("#")
  @upickle.implicits.key("Package")
  case Package extends UmlVisibility("~")
}
