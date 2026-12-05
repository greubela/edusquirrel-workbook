package it.evadid.homepage.webElements.editor.code.BlockEditor

import it.evadid.vm.editing.tree.BeNodePath

/** What a variable chosen in [[BlockVariableDialog]] is used for: a new assignment placed after a drop, or an
  * existing assignment.
  */
private[BlockEditor] enum BlockVariableTarget {
  case Place(placement: Placement)
  case Assignment(path: BeNodePath)
}
