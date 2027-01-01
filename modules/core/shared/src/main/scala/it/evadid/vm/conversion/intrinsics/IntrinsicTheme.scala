package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.defining.{BeDefineVariable, BeFunctionSignature, BeIntrinsic, SharedFunction}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.{BeDataType, StringLiteral}
import it.evadid.vm.conversion.neutral.{NeutralExpression, NeutralOperator}
import it.evadid.vm.conversion.neutral.NeutralExpression as E

import scala.collection.immutable.ListMap

/** How a language writes a call of a shared built-in or library function: the call `path` with `arity` arguments (any
  * arity when none) means `meaning` of its arguments in the neutral layer, unless the program defines `shadowedBy`
  * itself: a library it holds as its own definitions (Java's `WorkbookHelper`) or a Snap block. A name a built-in takes
  * shadows nothing, as reading renames a program's own definition of it ([[IntrinsicSpellings.reservedNames]]).
  * The meaning is none when the arguments do not fit (e.g. `Math.floor` of something other than a division).
  * A Snap block that names its function in a menu (`sqrt of`, `length of text`) has those `options` before its
  * arguments: written first, and read only where they stand ([[read]]).
  */
final case class IntrinsicSpelling(language: ProgrammingLanguage, path: Seq[String], arity: Option[Int], shadowedBy: Option[String],
    meaning: IntrinsicMeaning, options: Seq[String] = Nil) {
  /** What a call of `path` with `arguments`, the [[options]] first, means; none where it is not this spelling's call. */
  def read(arguments: Seq[NeutralExpression]): Option[NeutralExpression] = {
    val (chosen, values) = arguments.splitAt(options.size)
    Option.when(chosen == options.map(IntrinsicSpelling.option) && arity.forall(_ == values.size))(values).flatMap(meaning.of)
  }
}

/** What a spelling's call means: the shared `functions` it may call, and that call of its arguments in the neutral layer.
  * Most spellings mean one function; Python's `print` means each console output, by its options. None are named where
  * the language has an operator for the meaning (Python's `pow(a, b)` is `a ** b`).
  */
final case class IntrinsicMeaning(functions: Set[SharedFunction], of: Seq[NeutralExpression] => Option[NeutralExpression])

object IntrinsicMeaning {
  def apply(intrinsic: BeIntrinsic)(of: Seq[NeutralExpression] => Option[NeutralExpression]): IntrinsicMeaning =
    IntrinsicMeaning(Set(SharedFunction.BuiltIn(intrinsic)), of)
}

object IntrinsicSpelling {
  /** An option as a call's argument: the text the menu shows. */
  def option(name: String): NeutralExpression = E.Literal(StringLiteral.quote(name))
}

/** How a language writes a shared constant as a name or field: `path` (`pi`, `Math.PI`, `HIGH`, `Arduino.HIGH`) means
  * the call of the shared function `meaning` without arguments, unless the program defines the path's first name
  * itself ([[ReadIntrinsicCalls]]).
  */
final case class IntrinsicField(language: ProgrammingLanguage, path: Seq[String], meaning: Seq[String])

/** A call a language writes that has no shared meaning ([[IntrinsicSpellings.unsupportedCall]]): the call of `path`,
  * or with `wholeModule` every call into the module `path` names that no spelling reads (Python's `math.log`).
  */
final case class UnsupportedCall(language: ProgrammingLanguage, path: Seq[String], wholeModule: Boolean = false)

/** One theme of intrinsics (operators, math, conversions, lists, …): how each language writes them. Themes are listed in
  * [[IntrinsicSpellings]].
  */
trait IntrinsicTheme {
  def spellings: Seq[IntrinsicSpelling]

  def definitions: Seq[(String, BeFunctionSignature)] = Seq.empty

  /** The shared constants a language writes as names or fields. */
  def fields: Seq[IntrinsicField] = Seq.empty

  /** The calls of this theme's kind a language writes that are known to have no shared meaning. */
  def unsupported: Seq[UnsupportedCall] = Seq.empty

  /** How the binder resolves uses of this theme's operations whose meaning depends on types, in the order they are
    * tried.
    */
  private[conversion] def resolutions: Seq[TypedResolution] = Seq.empty

  /** Operations a language writes as methods of a value of this theme's type, by name and number of arguments. Which
    * values have the type is known only when binding, so the theme's resolutions read these
    * ([[TypedResolution.methods]]). The writers write them from here too ([[methodName]]): where several names mean one
    * operation, the first one in the table is the one written.
    */
  def methods: ListMap[(ProgrammingLanguage, String, Int), BeIntrinsic] = ListMap.empty

  /** The signature of `intrinsic`, one of [[methods]], called on a value of type `receiver`, without the receiver; none
    * when `receiver` is not of this theme's type. Editors list a value's methods so ([[IntrinsicSpellings.methodsOf]]).
    */
  def signature(intrinsic: BeIntrinsic, receiver: BeDataType): Option[BeFunctionSignature] = None

  /** The operation `language` writes as the method `name` with `arity` arguments of this theme's type, if any. */
  final def method(language: ProgrammingLanguage, name: String, arity: Int): Option[BeIntrinsic] = methods.get((language, name, arity))

  /** The method `language` writes `intrinsic` with `arity` arguments as: the first name in [[methods]]. */
  final def methodName(language: ProgrammingLanguage, intrinsic: BeIntrinsic, arity: Int): Option[String] =
    methods.collectFirst { case ((written, name, count), found) if written == language && count == arity && found == intrinsic => name }
}

/** The shared function a call names: its canonical `name`, its `intrinsic` (none for commands that are only drawn,
  * such as turtle stitches) and, where it has a fixed signature, its `definition`.
  */
final case class NamedIntrinsic(name: BeEntityName, intrinsic: Option[BeIntrinsic], definition: Option[BeFunctionSignature])

/** A theme the binder reads by name ([[named]]) instead of [[ReadIntrinsicCalls]]: a call is resolved in its scope,
  * where a parameter, variable or definition of the same name shadows it, and keeps its written name when the program
  * does not depend on the library of its intrinsic ([[it.evadid.vm.conversion.dependencies.KnownDependencies.libraryOf]]).
  * Its [[spellings]] are only written.
  */
trait NamedIntrinsicTheme extends IntrinsicTheme {
  /** The shared function a name written in any language means (`fd`, `turtle.forward`, `System.out.println`). */
  def named(written: String): Option[NamedIntrinsic]
}

private[intrinsics] object IntrinsicTheme {
  def function(name: String, parameters: Seq[(String, BeDataType)],
      output: BeDataType, intrinsic: BeIntrinsic): (String, BeFunctionSignature) = {
    name -> BeFunctionSignature.function(BeEntityName.fromLiteral(name),
      parameters.map((name, kind) => BeDefineVariable(BeEntityName.fromLiteral(name), kind)).toList,
      Some(BeDefineVariable(BeEntityName.fromLiteral("result"), output)), Some(intrinsic))
  }

  /** The operator `operator` of the two arguments, which the language writes as this call. */
  def binary(operator: NeutralOperator): IntrinsicMeaning = IntrinsicMeaning(Set(SharedFunction.Operator(operator.symbol)), {
    case Seq(left, right) => Some(E.Binary(operator, left, right))
    case _ => None
  })

  /** The built-in `intrinsic` with the same arguments. */
  def shared(intrinsic: BeIntrinsic): IntrinsicMeaning = IntrinsicMeaning(intrinsic)(arguments => Some(call(intrinsic, arguments*)))

  /** The operation `name` of the library `library`, the shared `owner.name`, with the same arguments. */
  def operation(library: BeIntrinsic, owner: String, name: String): IntrinsicMeaning =
    IntrinsicMeaning(Set(SharedFunction.Operation(library, name)), arguments => Some(E.Call(Seq(owner, name), arguments)))

  /** The call of the built-in `intrinsic` by its shared name ([[CoreLibrary.nameOf]]). */
  def call(intrinsic: BeIntrinsic, arguments: NeutralExpression*): NeutralExpression = E.Call(Seq(CoreLibrary.nameOf(intrinsic)), arguments)
}
