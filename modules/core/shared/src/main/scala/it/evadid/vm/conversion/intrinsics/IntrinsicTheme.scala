package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.defining.{BeDefineVariable, BeFunctionKind, BeFunctionSignature, BeIntrinsic, SharedFunction}
import it.evadid.vm.conversion.dependencies.LibraryDeclarations
import it.evadid.vm.conversion.neutral.NeutralExpression
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.execution.behaviour.{Behaviour, RuntimeValue}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType

/** A call a language writes that has no shared meaning ([[SharedOperations.unsupportedCall]]): the call of `path`,
  * or with `wholeModule` every call into the module `path` names that no operation reads (Python's `math.log`).
  */
final case class UnsupportedCall(language: ProgrammingLanguage, path: Seq[String], wholeModule: Boolean = false)

/** One theme of shared operations (operators, math, conversions, lists, …). Themes are listed in [[SharedOperations]]. */
private[vm] trait IntrinsicTheme {
  /** The operations, each with everything about it. */
  def operations: Seq[SharedOperation]

  /** Calls a language writes for one or several of the operations otherwise than by their notations. */
  def patterns: Seq[CallPattern] = Seq.empty

  /** The calls of this theme's kind a language writes that are known to have no shared meaning. */
  def unsupported: Seq[UnsupportedCall] = Seq.empty

  /** How the binder resolves uses of this theme's operations whose meaning depends on types, in the order they are
    * tried.
    */
  private[conversion] def resolutions: Seq[TypedResolution] = Seq.empty

  /** The built-ins among the operations. */
  final lazy val intrinsics: Set[BeIntrinsic] = operations.map(_.function).collect { case SharedFunction.BuiltIn(intrinsic) => intrinsic }.toSet
}

private[intrinsics] object IntrinsicTheme {
  private def signature(name: String => BeEntityName)(intrinsic: BeIntrinsic, function: String, inputs: Seq[(String, BeDataType)], output: BeDataType) =
    BeFunctionSignature.function(name(function), inputs.map((input, kind) => BeDefineVariable(name(input), kind)).toList,
      Some(BeDefineVariable(name("result"), output)), Some(intrinsic))

  /** A built-in whose name only the neutral layer holds (`text_length`). */
  def function(intrinsic: BeIntrinsic, name: String, inputs: (String, BeDataType)*)(output: BeDataType): BeFunctionSignature =
    signature(BeEntityName.fromLiteral)(intrinsic, name, inputs, output)

  /** A built-in whose name writers spell in their style (`abs`, `fetch_text`). */
  def namedFunction(intrinsic: BeIntrinsic, name: String, inputs: (String, BeDataType)*)(output: BeDataType): BeFunctionSignature =
    signature(BeEntityName.fromUniversalNameInParts)(intrinsic, name, inputs, output)

  /** The function or value `name` of a library's Python file `text`, which says what it takes and answers. */
  def declared(intrinsic: BeIntrinsic, text: String, name: String): BeFunctionSignature =
    LibraryDeclarations(text).signatures(name, BeFunctionKind.Function(BeEntityName.fromUniversalNameInParts(name)), intrinsic).headOption
      .getOrElse(throw IllegalArgumentException(s"The library declares no $name."))

  /** Written as the call of `path`, and only read so. */
  def call(path: String*): Notation = Notation(SourceForm.Call(path))

  def method(name: String): Notation = Notation(SourceForm.Method(name))

  def field(path: String*): Notation = Notation(SourceForm.Field(path))

  def operator(symbol: String): Notation = Notation(SourceForm.Operator(symbol))

  def shape(source: NeutralExpression): Notation = Notation(SourceForm.Shape(source))

  /** Syntax the language's lowering reads and its writer writes ([[SourceForm.Syntax]]). */
  val syntax: Notation = Notation(SourceForm.Syntax)

  val index: Notation = Notation(SourceForm.Index)

  /** A Snap block that names its function `option` in a menu. */
  def menu(selector: String, option: String): Notation = Notation(SourceForm.Call(Seq(selector), Seq(option)))

  extension (notation: Notation) {
    /** `notation`, which the language also reads as `forms`. */
    def reading(forms: SourceForm*): Notation = notation.copy(alsoRead = notation.alsoRead ++ forms)
  }

  /** The call of the built-in `intrinsic` in the neutral layer ([[SharedOperation.called]]). */
  def call(intrinsic: BeIntrinsic, arguments: NeutralExpression*): NeutralExpression = 
    SharedOperations.of(intrinsic).flatMap(_.called(arguments)).getOrElse(throw IllegalArgumentException(s"$intrinsic has no name of its own."))

  /** A number that follows from the operands' numbers. */
  def number(result: List[Double] => Double): Behaviour = Behaviour.Computed(operands => RuntimeValue.Num(result(operands.numbers)))
}
