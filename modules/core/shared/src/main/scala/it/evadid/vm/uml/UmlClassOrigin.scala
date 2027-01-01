package it.evadid.vm.uml

import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.project.ModuleId

/** Where a class box comes from. Only the program's own classes can be edited; each names the module defining it once
  * its text is a module's (the boxes of a text alone name none). Library classes are those of `libraries`, which may
  * each add to one class (Java's `Math`). Unknown classes are what the program uses without anything defining it,
  * members of a library class the library lacks included ([[UmlMember.implied]]).
  */
enum UmlClassOrigin {
  case Program(module: Option[ModuleId])
  case Library(libraries: Set[BeDependency])
  case Unknown

  def editable: Boolean = this match {
    case Program(_) => true
    case Library(_) | Unknown => false
  }

  /** The libraries adding to a library class. */
  def ofLibraries: Set[BeDependency] = this match {
    case Library(libraries) => libraries
    case Program(_) | Unknown => Set.empty
  }

  /** The module defining a program class. */
  def definingModule: Option[ModuleId] = this match {
    case Program(module) => module
    case Library(_) | Unknown => None
  }
}
