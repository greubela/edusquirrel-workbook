package it.evadid.vm.editing.text

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.layer.*

/** Reading and adding the methods of a Java class source, on the declarations of its syntax tree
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

  /** Parameter binding identity, independent of source layout and annotations. */
  def sameParameters(first: FunctionDeclaration, second: FunctionDeclaration): Boolean =
    first.parameters.map(p => (p.name, p.typeText)) == second.parameters.map(p => (p.name, p.typeText))

  def lineSeparator(source: String): String =
    "\r\n|\r|\n".r.findFirstIn(source).getOrElse("\n")

  def methodDeclaration(returnType: String, name: String, parameters: String, isStatic: Boolean): String = {
    val modifiers = if isStatic then "public static" else "public"
    s"$modifiers $returnType $name($parameters) {\n    \n  }"
  }

  def insertMethod(source: String, owner: ClassDeclaration, declaration: String): String = {
    val brace = owner.body.end
    val newline = lineSeparator(source)
    val inserted = declaration.replaceAll("\r\n|\r|\n", newline)
    source.substring(0, brace) + s"$newline  $inserted$newline" + source.substring(brace)
  }
}
