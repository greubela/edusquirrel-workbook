package it.evadid.vm.editing.text

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.layer.*
import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.naming.BeEntityName

/** Editing one method of a Java class source at a time, on the declarations of its syntax tree
  * ([[it.evadid.vm.conversion.layer.ProgramDeclarations]]). Offsets are relative to the class source; library classes such
  * as the generated `Turtle` belong to the runtime and are not listed.
  */
object JavaMethodEditing {
  /** The source range an editor shows of a method (its declaration plus surrounding trivia). */
  final case class MethodRange(start: Int, end: Int) {
    def isWithin(source: String): Boolean = start >= 0 && end >= start && end <= source.length

    def replace(source: String, draft: String): Option[(String, MethodRange)] =
      Option.when(isWithin(source))(
        (SourceText.replaced(source, start, end, draft), MethodRange(start, start + draft.length))
      )
  }

  /** The 1-based line `range` starts on, or 1 without a valid range. */
  def firstLineNumber(source: String, range: Option[MethodRange]): Int =
    range.filter(_.isWithin(source)).fold(1)(current => SourceLines(source).line(current.start))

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

  def replaceMethod(source: String, function: FunctionDeclaration, draft: String): String =
    SourceText.replaced(source, function.span.start, function.span.end, draft)

  /** The method an edited `range` now holds: the only one (or the last of several) with only trivia around it. */
  def findEditedMethod(
      source: String,
      currentClasses: Vector[ClassDeclaration],
      previous: FunctionDeclaration,
      range: MethodRange
  ): Option[FunctionDeclaration] =
    if !range.isWithin(source) then None
    else {
      val parsed = ProgrammingStateConverter.source(source, AppLanguage.Java)

      def framed(first: FunctionDeclaration, last: FunctionDeclaration) =
        parsed.onlyTriviaAround(range.start, first.span.start, Nil) && parsed.onlyTriviaAround(last.span.end, range.end, Nil)

      currentClasses.filter(_.name == previous.owner.getOrElse("")) match
        case Vector(owner) if range.start >= owner.body.start && range.end <= owner.body.end =>
          owner.functions.filter(function => function.span.start >= range.start && function.span.end <= range.end) match
            case Vector(function) if framed(function, function) => Some(function)
            case functions if functions.size > 1 && framed(functions.head, functions.last) => Some(functions.last)
            case _ => None
        case _ => None
    }

  /** Same class, name and signature; offsets and bodies may differ. */
  def sameMethod(first: FunctionDeclaration, second: FunctionDeclaration): Boolean =
    first.owner == second.owner && first.name == second.name &&
      first.returnType == second.returnType && sameParameters(first, second)

  /** Parameter binding identity, independent of source layout and annotations. */
  def sameParameters(first: FunctionDeclaration, second: FunctionDeclaration): Boolean =
    first.parameters.map(p => (p.name, p.typeText)) == second.parameters.map(p => (p.name, p.typeText))

  def findSelection(classes: Vector[ClassDeclaration], previous: FunctionDeclaration): Option[FunctionDeclaration] =
    classes.filter(_.name == previous.owner.getOrElse("")) match
      case Vector(owner) => owner.functions.filter(sameMethod(_, previous)) match
        case Vector(function) => Some(function)
        case _ => None
      case _ => None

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
