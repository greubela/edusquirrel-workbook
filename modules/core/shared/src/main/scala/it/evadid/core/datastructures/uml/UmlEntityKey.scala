package it.evadid.core.datastructures.uml

final case class UmlEntityKey(className: String, member: Option[UmlMemberKey]) derives upickle.default.ReadWriter {
  /** Whether this entry is a function or method of its class. */
  def isFunction: Boolean = member.exists(_.kind == UmlEntityKind.Function)
}
