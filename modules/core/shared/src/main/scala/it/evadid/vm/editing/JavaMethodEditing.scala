package it.evadid.vm.editing

import it.evadid.vm.parsing.source.{JavaClassDeclaration, JavaMethodDeclaration, SourceLines, SourceParsing}
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.pipeline.javacode.JavaModifier

/** Editing one method of a Java class source at a time, on the declarations of its syntax tree
  * ([[it.evadid.vm.parsing.source.JavaDeclarations]]). Offsets are relative to the class source; library classes such
  * as the generated `Turtle` belong to the runtime and are not listed.
  */
object JavaMethodEditing {
  /** The source range an editor shows of a method (its declaration plus surrounding trivia). */
  final case class MethodRange(start: Int, end: Int) {
    def isWithin(source: String): Boolean = start >= 0 && end >= start && end <= source.length

    def replace(source: String, draft: String): Option[(String, MethodRange)] =
      Option.when(isWithin(source))(
        (source.substring(0, start) + draft + source.substring(end), MethodRange(start, start + draft.length))
      )
  }

  /** The 1-based line `range` starts on, or 1 without a valid range. */
  def firstLineNumber(source: String, range: Option[MethodRange]): Int =
    range.filter(_.isWithin(source)).fold(1)(current => SourceLines(source).line(current.start))

  /** Whether `code` is a complete program: the grammar reads all of it, so every bracket, string and comment is closed. */
  def parses(code: String): Boolean = SourceParsing.parse(code, SourceLanguage.Java).unreadable.isEmpty

  /** The `static void main(String[] args)` entry point, if it is the only `main` (of class `Main`, if present). */
  def initialMethod(source: String, requirePublicMain: Boolean = true): Option[JavaMethodDeclaration] =
    Option.when(SourceParsing.parse(source, SourceLanguage.Java).balanced)(discover(source)).flatMap { classes =>
      val entryClasses = if !requirePublicMain && classes.exists(_.name == "Main") then classes.filter(_.name == "Main") else classes
      entryClasses.flatMap(_.functions).filter(_.name == "main") match
        case Vector(function) if function.returnType.contains("void") && function.isStatic &&
          (!requirePublicMain || function.modifiers.contains(JavaModifier.Public)) &&
          function.parameters.map(_.typeText).exists(Set("String[]", "java.lang.String[]")) &&
          findSelection(classes, function).isDefined => Some(function)
        case _ => None
    }

  /** The program's classes, each with its methods that have a body. */
  def discover(source: String): Vector[JavaClassDeclaration] =
    SourceParsing.parse(source, SourceLanguage.Java).declarations.programClasses
      .map(owner => owner.copy(members = owner.members.filter {
        case function: JavaMethodDeclaration => function.hasBody
        case _ => true
      }))

  def replaceMethod(source: String, function: JavaMethodDeclaration, draft: String): String =
    source.substring(0, function.span.start) + draft + source.substring(function.span.end)

  /** The method an edited `range` now holds: the only one (or the last of several) with only trivia around it. */
  def findEditedMethod(
      source: String,
      currentClasses: Vector[JavaClassDeclaration],
      previous: JavaMethodDeclaration,
      range: MethodRange
  ): Option[JavaMethodDeclaration] =
    if !range.isWithin(source) then None
    else {
      val parsed = SourceParsing.parse(source, SourceLanguage.Java)
      def framed(first: JavaMethodDeclaration, last: JavaMethodDeclaration) =
        parsed.onlyTriviaAround(range.start, first.span.start, Nil) && parsed.onlyTriviaAround(last.span.end, range.end, Nil)
      currentClasses.filter(_.name == previous.className) match
        case Vector(owner) if range.start >= owner.body.start && range.end <= owner.body.end =>
          owner.functions.filter(function => function.span.start >= range.start && function.span.end <= range.end) match
            case Vector(function) if framed(function, function) => Some(function)
            case functions if functions.size > 1 && framed(functions.head, functions.last) => Some(functions.last)
            case _ => None
        case _ => None
    }

  /** Same class, name and signature; offsets and bodies may differ. */
  def sameMethod(first: JavaMethodDeclaration, second: JavaMethodDeclaration): Boolean =
    first.className == second.className && first.name == second.name &&
      first.returnType == second.returnType && first.parameters == second.parameters

  def findSelection(classes: Vector[JavaClassDeclaration], previous: JavaMethodDeclaration): Option[JavaMethodDeclaration] =
    classes.filter(_.name == previous.className) match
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

  def insertMethod(source: String, owner: JavaClassDeclaration, declaration: String): String = {
    val brace = owner.closingBrace
    val newline = lineSeparator(source)
    val inserted = declaration.replaceAll("\r\n|\r|\n", newline)
    source.substring(0, brace) + s"$newline  $inserted$newline" + source.substring(brace)
  }
}
