package it.evadid.vm.pipeline.intrinsics

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.pipeline.neutral.NeutralExpression
import it.evadid.vm.pipeline.neutral.NeutralExpression as E

/** Module 5: how Java and Python write the shared built-ins and library calls, by theme ([[IntrinsicTheme]]), read by
  * [[ReadIntrinsicCalls]] and the binder, and written by the writers ([[spelling]]). Where several spellings mean the
  * same call, the first one in the table is the one written.
  */
object IntrinsicSpellings {
  val themes: Seq[IntrinsicTheme] = Seq(OperatorIntrinsics, MathIntrinsics, TextIntrinsics, ConversionIntrinsics, ListIntrinsics, SetIntrinsics, DictIntrinsics,
    LibraryIntrinsics, TurtleIntrinsics, SystemIntrinsics)

  /** The spellings reading rewrites to their meaning; themes the binder reads by name are only written. */
  val all: Seq[IntrinsicSpelling] = themes.filterNot(_.readByName).flatMap(_.spellings)

  private val written: Seq[IntrinsicSpelling] = themes.flatMap(_.spellings)

  /** Standard calls known to have no shared semantics. User declarations take precedence in the front ends. */
  def unsupportedCall(language: ProgrammingLanguage, path: Seq[String], arity: Int): Option[String] = {
    val python = Set("round", "chr", "ord", "isinstance", "type", "input", "sum", "sorted", "enumerate")
    val java = Set("System.out.print", "System.out.printf", "System.err.print", "System.err.printf", "String.format", "String.join",
      "Integer.toString", "Long.toString", "Double.toString", "Collections.sort", "java.util.Collections.sort")
    Option.when(language == AppLanguage.Python && (path.size == 1 && python(path.head) ||
      path.headOption.exists(Set("math", "random")) && of(language, path).isEmpty) ||
      language == AppLanguage.Java && java(path.mkString(".")))(s"${path.mkString(".")} has no shared form.")
  }

  /** The operation a language writes as the method `name` of a list, if any. */
  def listMethod(language: ProgrammingLanguage, name: String, arity: Int): Option[it.evadid.vm.code.defining.BeIntrinsic] =
    ListIntrinsics.methods.get((language, name, arity))

  /** The operation a language writes as the method `name` of a set, if any. */
  def setMethod(language: ProgrammingLanguage, name: String, arity: Int): Option[it.evadid.vm.code.defining.BeIntrinsic] =
    SetIntrinsics.methods.get((language, name, arity))

  /** The operation a language writes as the method `name` of a dictionary, if any. */
  def dictMethod(language: ProgrammingLanguage, name: String, arity: Int): Option[it.evadid.vm.code.defining.BeIntrinsic] =
    DictIntrinsics.methods.get((language, name, arity))

  /** The spellings of `language` for a call of `path`. */
  def of(language: ProgrammingLanguage, path: Seq[String]): Seq[IntrinsicSpelling] = all.filter(spelling => spelling.language == language && spelling.path == path)

  /** The neutral meaning of a call, if `language` spells a shared function so and `defined` (the program's own
    * functions and classes) does not shadow it.
    */
  def meaning(language: ProgrammingLanguage, path: Seq[String], arguments: Seq[NeutralExpression], defined: Set[String]): Option[NeutralExpression] =
    of(language, path).iterator.filter(spelling => spelling.arity.forall(_ == arguments.size) && spelling.shadowedBy.forall(!defined(_)))
      .flatMap(_.meaning(arguments)).nextOption()

  /** How `language` writes a call of the shared function of `path` (`Seq("abs")`, `Seq("turtle", "pen_up")`) with
    * `arity` arguments: the path of the first spelling that means exactly that call.
    */
  def spelling(language: ProgrammingLanguage, path: Seq[String], arity: Int): Option[Seq[String]] = {
    val placeholders = Seq.tabulate(arity)(index => E.Name(s"argument$index"))
    written.find(spelling => spelling.language == language && spelling.arity.forall(_ == arity) &&
      spelling.meaning(placeholders).contains(E.Call(path, placeholders))).map(_.path)
  }

  /** The shared function name a call means, for analyses that see calls before the neutral layer (e.g. which libraries
    * a text uses).
    */
  def sharedName(language: ProgrammingLanguage, path: Seq[String], arity: Int): Option[String] =
    meaning(language, path, Seq.fill(arity)(E.NoneValue), Set.empty).collect { case E.Call(Seq(name), _) => name }
}
