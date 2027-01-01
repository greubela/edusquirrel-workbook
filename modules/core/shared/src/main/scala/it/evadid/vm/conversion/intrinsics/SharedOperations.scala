package it.evadid.vm.conversion.intrinsics

import it.evadid.core.datastructures.language.AppLanguage.{ProgrammingLanguage, SnapLanguage}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeFunctionSignature, BeIntrinsic, SharedFunction}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.neutral.NeutralExpression
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.vm.naming.SourceNames
import it.evadid.vm.types.BeDataType

/** Module 5: the operations the languages share ([[SharedOperation]]), by theme ([[IntrinsicTheme]]), found by what a
  * call means ([[of]]) for the writers and the shared runtime, and by what a language writes ([[meaning]], [[resolve]])
  * for reading.
  */
private[vm] object SharedOperations {
  val themes: Seq[IntrinsicTheme] = Seq(OperatorIntrinsics, MathIntrinsics, TextIntrinsics, ConversionIntrinsics, ListIntrinsics, SetIntrinsics, DictIntrinsics,
    InputIntrinsics, TurtleIntrinsics, SystemIntrinsics, ArduinoIntrinsics, RobotIntrinsics)

  private val namedThemes: Seq[NamedIntrinsicTheme] = themes.collect { case theme: NamedIntrinsicTheme => theme }

  private val operations: Seq[SharedOperation] = themes.flatMap(_.operations)

  private val byFunction: Map[SharedFunction, Seq[SharedOperation]] = operations.groupBy(_.function)

  // What a call means

  def of(function: SharedFunction): Option[SharedOperation] = byFunction.get(function).flatMap(_.headOption)

  def of(intrinsic: BeIntrinsic): Option[SharedOperation] = of(SharedFunction.BuiltIn(intrinsic))

  /** The operation `call` is, none for the program's own functions; an operator's by the static types of its operands. */
  def of(call: BeFunctionCall): Option[SharedOperation] = SharedFunction.of(call.signature).flatMap {
    case SharedFunction.Operator(symbol) => operators.get(symbol).flatMap(_.find(takes(_, call.arguments)))
    case function => of(function)
  }

  /** Whether `arguments` are texts where the only or one of the signatures of `operation` takes texts. */
  private def takes(operation: SharedOperation, arguments: Seq[BeExpression]): Boolean = !isOnText(operation) || operation.definitions.exists(definition =>
    definition.inputs.size == arguments.size && definition.inputs.zip(arguments).forall((input, argument) =>
      input.variableType != BeDataType.String || argument.staticInformationExpression.staticType == BeDataType.String))

  /** The operator `symbol` on texts or on other values, where these are two operations (`+`, `<`). */
  def operator(symbol: String, ofText: Boolean): Option[SharedOperation] =
    operators.get(symbol).flatMap(found => if ofText then found.headOption else found.lastOption)

  private def isOnText(operation: SharedOperation): Boolean = operation.definitions.exists(_.inputs.exists(_.variableType == BeDataType.String))

  /** The operations of each operator, the one on texts before the one on other values. */
  private val operators: Map[String, Seq[SharedOperation]] =
    byFunction.collect { case (SharedFunction.Operator(symbol), found) => symbol -> found.sortBy(!isOnText(_)) }

  /** The operators' signatures by symbol, those of whole numbers before those of decimals. */
  val operatorSignatures: Seq[(String, BeFunctionSignature)] = operations.map(operation => (operation.function, operation.definitions)).collect {
    case (SharedFunction.Operator(symbol), definitions) => definitions.map(symbol -> _)
  }.flatten

  /** The built-ins with the same signature for every call, which every program has; operations of a library are none. */
  val builtIns: Seq[(BeIntrinsic, BeFunctionSignature)] = operations.map(operation => (operation.function, operation.definitions)).collect {
    case (SharedFunction.BuiltIn(intrinsic), definitions) => definitions.map(intrinsic -> _)
  }.flatten

  /** `operation` called on `receiver`. */
  def onReceiver(operation: SharedOperation, receiver: BeExpression, arguments: List[BeExpression]): BeFunctionCall = operation.definitions.headOption match {
    case Some(definition) => BeFunctionCall(definition, receiver +: arguments)
    case None => operation.methodOf(receiver.staticInformationExpression.staticType)
      .fold(throw IllegalArgumentException(s"${operation.function} is no method of this value."))(BeFunctionCall.on(receiver, _, arguments))
  }

  // What a language writes, known without types

  /** The shared function a call of `written` means in a theme the binder reads by name, in any language. */
  def named(written: String): Option[NamedIntrinsic] = namedThemes.iterator.flatMap(_.named(written)).nextOption()

  /** The patterns and notations of each name or path a language calls. */
  private final case class Written(patterns: Seq[CallPattern], forms: Seq[(SharedOperation, SourceForm)]) {
    /** Whether the type of the value it is called on tells which operation it is (`len`), so that the binder reads it. */
    val typed: Boolean = forms.exists(_._1.signature.isInstanceOf[OperationSignature.OfReceiver])
  }

  private def byPath(operations: Seq[SharedOperation], patterns: Seq[CallPattern], language: ProgrammingLanguage): Map[Seq[String], Written] = {
    val forms = operations.flatMap(operation => operation.forms(language).flatMap(form => form.path.map(_ -> (operation, form)))).groupMap(_._1)(_._2)
    val read = patterns.filter(_.language == language).groupBy(_.path)
    (forms.keySet ++ read.keySet).map(path => path -> Written(read.getOrElse(path, Nil), forms.getOrElse(path, Nil))).toMap
  }

  private val languages: Seq[ProgrammingLanguage] = operations.flatMap(_.notations.keys).distinct

  private val written: Map[ProgrammingLanguage, Map[Seq[String], Written]] =
    languages.map(language => language -> byPath(operations, themes.flatMap(_.patterns), language)).toMap

  /** What reading rewrites to its meaning. Themes the binder reads by name ([[named]]) are read so where a program calls
    * them by name; Snap calls them by block (`turn`, `bubble`), which only their notations name.
    */
  private val read: Map[ProgrammingLanguage, Map[Seq[String], Written]] = {
    val unnamed = themes.filterNot(namedThemes.contains)
    written.map {
      case (SnapLanguage, all) => SnapLanguage -> all
      case (language, _) => language -> byPath(unnamed.flatMap(_.operations), unnamed.flatMap(_.patterns), language).filterNot(_._2.typed)
    }
  }

  private def readAs(language: ProgrammingLanguage, path: Seq[String]): Option[Written] = read.get(language).flatMap(_.get(path))

  /** Whether `language` writes a built-in as a call of `path`, which [[meaning]] reads. */
  def spells(language: ProgrammingLanguage, path: Seq[String]): Boolean = readAs(language, path).exists(found =>
    found.patterns.nonEmpty || found.forms.exists((_, form) => !form.isInstanceOf[SourceForm.Field]))

  /** The neutral meaning of a call, if `language` writes a shared function so and `defined` (the program's own functions
    * and classes, such as a library it holds: Java's `WorkbookHelper`) does not shadow it; none for arguments that fit no form, which
    * the front ends report ([[misfitting]]).
    */
  def meaning(language: ProgrammingLanguage, path: Seq[String], arguments: Seq[NeutralExpression], defined: Set[String]): Option[NeutralExpression] =
    readAs(language, path).filterNot(_ => path.headOption.exists(defined)).flatMap { found =>
      def patterned = found.patterns.iterator.flatMap(_.read(arguments))

      def fitting = found.forms.iterator.flatMap((operation, form) => form.read(E.Call(path, arguments), operation.arity).flatMap(operation.called))

      (patterned ++ fitting).nextOption()
    }

  /** Why a call of `path` stays as the source writes it: `language` writes a built-in so, but with other `arguments`. The
    * front ends ask while they still hold the call's source.
    */
  def misfitting(language: ProgrammingLanguage, path: Seq[String], arguments: Seq[NeutralExpression], defined: Set[String]): Option[UnsupportedReason] =
    Option.when(spells(language, path) && !path.headOption.exists(defined) && meaning(language, path, arguments, defined).isEmpty)(UnsupportedReason.SharedArguments)

  /** The constants `language` writes as names or fields (`Math.PI`, `pi`, `HIGH`), as their calls without arguments. */
  private val constants: Map[ProgrammingLanguage, Map[Seq[String], NeutralExpression]] = written.view.mapValues(_.flatMap((path, found) =>
    found.forms.collectFirst { case (operation, _: SourceForm.Field) if operation.arity.contains(0) => operation.called(Nil) }.flatten.map(path -> _))).toMap

  /** The meaning of the constant `language` writes as the name or field `path`, if any. */
  def constant(language: ProgrammingLanguage, path: Seq[String]): Option[NeutralExpression] = constants.get(language).flatMap(_.get(path))

  private val unsupported: Seq[UnsupportedCall] = themes.flatMap(_.unsupported)

  /** Standard calls known to have no shared semantics ([[IntrinsicTheme.unsupported]]). User declarations take
    * precedence in the front ends.
    */
  def unsupportedCall(language: ProgrammingLanguage, path: Seq[String]): Option[UnsupportedReason] =
    Option.when(unsupported.exists(call => call.language == language &&
      (if call.wholeModule then path.headOption == call.path.headOption && !spells(language, path) else call.path == path)))(
      UnsupportedReason.NoSharedCall(path.mkString(".")))

  /** The names built-ins take in `language`, which a program's own definitions do not share: its library's
    * ([[SourceNames.libraryNames]]), its [[constants]]' (Python's `pi`) and the names the binder reads by name in every
    * language: console output's ([[SystemIntrinsics.names]]: `print`, `println`) and the conversions'
    * ([[ConversionIntrinsics.names]]: `str`). Reading renames a program's own definition of one ([[ReadIntrinsicCalls]]),
    * so a call of such a name always means the built-in.
    */
  def reservedNames(language: ProgrammingLanguage): Set[String] =
    SourceNames.libraryNames.getOrElse(language, Set.empty) ++ constants.get(language).toSeq.flatMap(_.keys).flatMap(_.headOption) ++
      SystemIntrinsics.names ++ ConversionIntrinsics.names

  /** `name` as a program written in `language` spells it: a name reading renamed as a built-in's ([[reservedNames]]:
    * `len_`) without its underscore, as messages name it.
    */
  def asWritten(language: ProgrammingLanguage, name: String): String =
    SourceNames.keptApartFrom(name).filter(reservedNames(language)).getOrElse(name)

  /** The shared function name a call means, for analyses that see calls before the neutral layer (e.g. which libraries
    * a text uses).
    */
  def sharedName(language: ProgrammingLanguage, path: Seq[String], arity: Int): Option[String] =
    meaning(language, path, Seq.fill(arity)(E.NoneValue), Set.empty).collect { case E.Call(Seq(name), _) => name }

  // What a language writes, by type

  private val resolutions: Seq[TypedResolution] = themes.flatMap(_.resolutions)

  /** What `use`, written in `language`, means by its operands' types: the first theme resolution that applies
    * ([[TypedResolution]]); none when the binder binds it as it is.
    */
  private[conversion] def resolve(language: ProgrammingLanguage, use: TypedUse): Option[Resolved] =
    resolutions.iterator.flatMap(_.resolve(language, use)).nextOption()

  /** The operations `language` writes as the function `name` of a value whose type tells which one it is (`len`). */
  def typedFunctions(language: ProgrammingLanguage, name: String): Seq[SharedOperation] =
    written.get(language).flatMap(_.get(Seq(name))).filter(_.typed).toSeq.flatMap(_.forms.map(_._1))

  /** The methods a value of type `receiver` has in `language`, each name with its signature, by name. */
  def methodsOf(language: ProgrammingLanguage, receiver: BeDataType): Vector[(String, BeFunctionSignature)] =
    operations.toVector.flatMap(operation => operation.methods(language).flatMap(name => operation.methodOf(receiver).map(name -> _)))
      .sortBy((name, function) => (name, function.inputs.size))

  /** The attributes a value of type `receiver` has in `language`, each name with the signature of the operation that
    * answers it: Java's `length` of a list or array.
    */
  def attributesOf(language: ProgrammingLanguage, receiver: BeDataType): Vector[(String, BeFunctionSignature)] =
    operations.toVector.flatMap(operation => operation.forms(language).collect { case SourceForm.Field(Seq(name)) => name }
      .flatMap(name => operation.methodOf(receiver).map(name -> _)))

  /** Whether a value of some type has the attribute `name` in `language` ([[attributesOf]]). */
  def isAttribute(language: ProgrammingLanguage, name: String): Boolean = operations.exists(operation =>
    operation.signature.isInstanceOf[OperationSignature.OfReceiver] && operation.forms(language).contains(SourceForm.Field(Seq(name))))

  // For editors and diagrams

  /** The paths by which `language` calls the built-ins (`len`, `abs`, `Math.sqrt`), each once: what a program can call
    * without declaring it, which editors complete ([[it.evadid.vm.conversion.views.MemberCompletion.names]]).
    */
  def calls(language: ProgrammingLanguage): Vector[Seq[String]] = operations.toVector.filter(_.function.isInstanceOf[SharedFunction.BuiltIn])
    .flatMap(_.written(language)).collect { case SourceForm.Call(path, Nil) => path }.distinct

  /** The shared functions a call of `path`, or its constant, may mean in `language`. */
  def functions(language: ProgrammingLanguage, path: Seq[String]): Set[SharedFunction] =
    named(path.mkString(".")).flatMap(function => function.intrinsic.map(SharedFunction(_, function.name.universalInterpretation()))).toSet ++
      written.get(language).flatMap(_.get(path)).toSeq.flatMap(found => found.patterns.flatMap(_.operations) ++ found.forms.map(_._1.function))
}
