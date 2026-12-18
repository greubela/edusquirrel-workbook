package it.evadid.vm.editing.text

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.layer.*
import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.naming.BeEntityName

/** Reading the methods of a Java class source, on the declarations of its syntax tree
  * ([[it.evadid.vm.conversion.layer.ProgramDeclarations]]). Offsets are relative to the class source; library classes such
  * as the generated `Turtle` belong to the runtime and are not listed.
  */
object JavaMethodEditing {
  /** Whether `code` is a complete program: the grammar reads all of it, so every bracket, string and comment is closed. */
  def parses(code: String): Boolean = ProgrammingStateConverter.source(code, AppLanguage.Java).unreadable.isEmpty

  /** The program's classes, each with its methods that have a body. */
  def discover(source: String): Vector[ClassDeclaration] =
    ProgrammingStateConverter.source(source, AppLanguage.Java).declarations.programClasses
      .map(owner => owner.copy(members = owner.members.filter {
        case function: FunctionDeclaration => function.hasBody
        case _ => true
      }))

  /** The owners whose methods the source of the owner stored as `owner` holds: a `.jsh` module's module code
    * ([[PythonMethodEditing.module]]) as one unnamed owner of its methods outside classes that have a body, else its
    * classes ([[discover]]).
    */
  def discover(source: String, owner: BeEntityName): Vector[ClassDeclaration] =
    if owner != PythonMethodEditing.module then discover(source)
    else {
      val lines = SourceLines(source)
      val whole = lines.span(0, source.length)
      Vector(ClassDeclaration("", whole, whole, None,
        ProgrammingStateConverter.source(source, AppLanguage.Java).declarations.functions.filter(_.hasBody), DeclarationModifiers(
          BeVisibility.Package)))
    }

  /** Parameter binding identity, independent of source layout and annotations. */
  def sameParameters(first: FunctionDeclaration, second: FunctionDeclaration): Boolean =
    first.parameters.map(p => (p.name, p.typeText)) == second.parameters.map(p => (p.name, p.typeText))
}
