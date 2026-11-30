package it.evadid.homepage.webElements.editor.code.uml

import it.evadid.core.datastructures.uml.UmlClass

/** A class tool's open dialog in [[UmlStructurePanel]]. */
private[uml] enum UmlClassRequest {
  case Rename(umlClass: UmlClass, name: String, failed: Boolean = false)
  case Delete(umlClass: UmlClass)

  def umlClass: UmlClass
}
