package it.evadid.homepage.webElements.editor.code.uml

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.uml.{UmlClass, UmlEntityKey}
import it.evadid.vm.naming.BeEntityName

/** How an editor changes the structure its class diagram shows: the actions adding classes and members, and
  * renaming and deleting the program's own classes. [[UmlStructurePanel]] offers them as buttons.
  */
trait UmlStructure {
  /** The open dialog, if any. */
  def dialog: Modifier[HtmlElement]
  def addClass: UmlAction
  /** The buttons adding members to the program's class `umlClass`. */
  def addMembers(umlClass: UmlClass): Seq[UmlAction]
  /** The buttons changing the selected function `key` of `umlClass` (removing it); shown with the adding buttons. */
  def functionActions(umlClass: UmlClass, key: UmlEntityKey): Seq[UmlAction] = Nil
  /** Called when the attribute `name` of the class stored under `className` is chosen. */
  def chooseAttribute(className: BeEntityName, name: String): Unit = ()
  /** Whether `umlClass` is a class that can be renamed and deleted (not a module or the program itself). */
  def editsClass(umlClass: UmlClass): Boolean
  /** Renames `umlClass` and its uses, returning its new entry, or fails without changing anything. */
  def renameClass(umlClass: UmlClass, name: String): Option[UmlEntityKey]
  /** Deletes `umlClass`; uses of it elsewhere stay. */
  def deleteClass(umlClass: UmlClass): Unit
}
