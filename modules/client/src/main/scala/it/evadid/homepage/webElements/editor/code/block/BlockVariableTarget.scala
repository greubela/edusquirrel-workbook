package it.evadid.homepage.webElements.editor.code.block

import it.evadid.vm.editing.tree.BeNodePath

/** What a variable chosen in [[BlockVariableDialog]] is used for: a new assignment placed after a drop, or an
  * existing assignment.
  */
private[block] enum BlockVariableTarget {
  case Place(placement: Placement)
  case Assignment(path: BeNodePath)
}
