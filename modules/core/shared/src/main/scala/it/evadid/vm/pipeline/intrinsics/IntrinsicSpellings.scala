package it.evadid.vm.pipeline.intrinsics

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.expressionjava.JavaSpelling
import it.evadid.vm.pipeline.neutral.{NeutralExpression, NeutralOperator}
import it.evadid.vm.pipeline.neutral.NeutralExpression as E

/** How a language writes a call of a shared built-in or library function: the call `path` with `arity` arguments (any
  * arity when none) means `meaning` of its arguments in the neutral layer, unless the program defines `shadowedBy`
  * itself. `meaning` gives none when the arguments do not fit (e.g. `Math.floor` of something other than a division).
  */
final case class IntrinsicSpelling(language: ProgrammingLanguage, path: Seq[String], arity: Option[Int], shadowedBy: Option[String],
    meaning: Seq[NeutralExpression] => Option[NeutralExpression])

/** Module 5: the one table of how Java and Python write the shared built-ins and library calls, read by
  * [[ReadIntrinsicCalls]]. Printers write the same spellings ([[JavaSpelling]], the Python printer).
  */
object IntrinsicSpellings {
  private def binary(operator: NeutralOperator): Seq[NeutralExpression] => Option[NeutralExpression] = {
    case Seq(left, right) => Some(E.Binary(operator, left, right))
    case _ => None
  }

  /** The shared function `name` with the same arguments. */
  private def shared(name: String): Seq[NeutralExpression] => Option[NeutralExpression] = arguments => Some(E.Call(Seq(name), arguments))

  private val java: Seq[IntrinsicSpelling] = {
    import AppLanguage.Java
    val lists = Seq(Seq("List", "of"), Seq("Arrays", "asList"), Seq("java", "util", "List", "of"))
      .map(path => IntrinsicSpelling(Java, path, None, None, items => Some(E.ListOf(items))))
    val helpers = KnownDependencies.arithmeticMethods.toSeq.map((method, symbol) =>
      // The arithmetic helper is a dependency: its calls are the shared operators unless the program defines its own class.
      IntrinsicSpelling(Java, Seq("WorkbookMath", method), Some(2), Some("WorkbookMath"), binary(NeutralOperator.bySymbol(symbol).get)))
    val library = KnownDependencies.javaFunctionNames.toSeq.map((path, function) => IntrinsicSpelling(Java, path, None, None, shared(function)))
    val builtins = JavaSpelling.calls.toSeq.map((path, function) => IntrinsicSpelling(Java, path, None, None, shared(function)))
    lists ++ Seq(
      IntrinsicSpelling(Java, Seq("Collections", "nCopies"), Some(2), None, {
        case Seq(length, value) => Some(E.ListFilled(length, value))
        case _ => None
      }),
      // The Java printer spells Python's floor division and power with java.lang.Math.
      IntrinsicSpelling(Java, Seq("Math", "floor"), Some(1), None, {
        case Seq(E.Binary(NeutralOperator.Divide, left, right)) => Some(E.Binary(NeutralOperator.FloorDivide, left, right))
        case Seq(truncated @ E.Call(Seq("int"), Seq(_))) => Some(truncated)
        case _ => None
      }),
      IntrinsicSpelling(Java, Seq("Math", "pow"), Some(2), None, binary(NeutralOperator.Power))) ++ helpers ++ library ++ builtins
  }

  private val python: Seq[IntrinsicSpelling] = {
    import AppLanguage.Python
    Seq(
      IntrinsicSpelling(Python, Seq("math", "fmod"), Some(2), None, binary(NeutralOperator.Fmod)),
      IntrinsicSpelling(Python, Seq("pow"), Some(2), Some("pow"), binary(NeutralOperator.Power)),
      IntrinsicSpelling(Python, Seq("math", "pow"), Some(2), None, binary(NeutralOperator.Power)),
      IntrinsicSpelling(Python, Seq("math", "sqrt"), None, None, shared("sqrt")),
      IntrinsicSpelling(Python, Seq("random", "random"), None, None, shared("random")))
  }

  val all: Seq[IntrinsicSpelling] = java ++ python

  /** The list operations each language writes as a method of a list, by name and number of arguments; which values are
    * lists is known only when binding, so the binder reads this table.
    */
  private val listMethods: Map[(ProgrammingLanguage, String, Int), it.evadid.vm.code.defining.BeIntrinsic] = {
    import it.evadid.vm.code.defining.BeIntrinsic.*
    Map((AppLanguage.Java, "get", 1) -> ListGet, (AppLanguage.Java, "set", 2) -> ListSet, (AppLanguage.Java, "add", 1) -> ListAppend,
      (AppLanguage.Java, "size", 0) -> ListLength, (AppLanguage.Python, "append", 1) -> ListAppend)
  }

  def listMethod(language: ProgrammingLanguage, name: String, arity: Int): Option[it.evadid.vm.code.defining.BeIntrinsic] =
    listMethods.get((language, name, arity))

  /** How a language counts a list's items when that is no method: Java's array attribute `xs.length`, Python's `len(xs)`. */
  def lengthAttribute(language: ProgrammingLanguage): Option[String] = Option.when(language == AppLanguage.Java)("length")
  def lengthFunction(language: ProgrammingLanguage): Option[String] = Option.when(language == AppLanguage.Python)("len")

  /** The spellings of `language` for a call of `path`. */
  def of(language: ProgrammingLanguage, path: Seq[String]): Seq[IntrinsicSpelling] = all.filter(spelling => spelling.language == language && spelling.path == path)

  /** The neutral meaning of a call, if `language` spells a shared function so and `defined` (the program's own
    * functions and classes) does not shadow it.
    */
  def meaning(language: ProgrammingLanguage, path: Seq[String], arguments: Seq[NeutralExpression], defined: Set[String]): Option[NeutralExpression] =
    of(language, path).iterator.filter(spelling => spelling.arity.forall(_ == arguments.size) && spelling.shadowedBy.forall(!defined(_)))
      .flatMap(_.meaning(arguments)).nextOption()

  /** The shared function name a call means, for analyses that see calls before the neutral layer (e.g. which libraries
    * a text uses).
    */
  def sharedName(language: ProgrammingLanguage, path: Seq[String], arity: Int): Option[String] =
    meaning(language, path, Seq.fill(arity)(E.NoneValue), Set.empty).collect { case E.Call(Seq(name), _) => name }
}
