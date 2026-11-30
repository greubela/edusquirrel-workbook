package it.evadid.homepage.webElements.editor.code.uml

import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.editing.BeNodePath
import it.evadid.vm.types.BeDataType

/** The open dialog of [[BeStructure]] with its draft. */
private[uml] enum BeStructureForm {
  case AddClass(name: String)
  /** A function of the program, or a method of the class at `owner`. */
  case AddFunction(owner: Option[BeNodePath], name: String, parameters: List[(String, BeDataType)], result: Option[BeDataType],
      visibility: BeVisibility = BeVisibility.Public)
  case AddAttribute(owner: BeNodePath, name: String, dataType: BeDataType, visibility: BeVisibility = BeVisibility.Public)

  def name: String

  /** The class the form adds to, if any. */
  def addsTo: Option[BeNodePath] = this match {
    case AddClass(_) => None
    case AddFunction(owner, _, _, _, _) => owner
    case AddAttribute(owner, _, _, _) => Some(owner)
  }
}
