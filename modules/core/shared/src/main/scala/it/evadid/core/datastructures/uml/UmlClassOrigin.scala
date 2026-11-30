package it.evadid.core.datastructures.uml

/** Where a class box comes from. Only the program's own classes can be edited; library classes are provided by
  * the environment (recognized dependencies), and unknown classes are what the program uses without anything
  * defining it. A library box can also list implied members ([[UmlMember.implied]]) the library lacks.
  */
enum UmlClassOrigin derives upickle.default.ReadWriter {
  @upickle.implicits.key("Program")
  case Program
  @upickle.implicits.key("Library")
  case Library
  @upickle.implicits.key("Unknown")
  case Unknown

  def editable: Boolean = this == Program
}
