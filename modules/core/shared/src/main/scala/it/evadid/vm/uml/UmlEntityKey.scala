package it.evadid.vm.uml

import it.evadid.vm.editing.text.PythonMethodEditing

final case class UmlEntityKey(className: String, member: Option[UmlMemberKey])

object UmlEntityKey {
  /** The box of the program's module code, which the editors title "global code" in the reader's language. */
  val globalCode: UmlEntityKey = UmlEntityKey(PythonMethodEditing.module.spelling(), None)
}
