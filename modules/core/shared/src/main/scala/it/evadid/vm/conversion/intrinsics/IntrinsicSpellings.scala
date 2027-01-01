package it.evadid.vm.conversion.intrinsics

import it.evadid.vm.diagnostics.UnsupportedReason
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.defining.{BeFunctionSignature, BeIntrinsic, SharedFunction}
import it.evadid.vm.conversion.neutral.NeutralExpression
import it.evadid.vm.types.BeDataType
import it.evadid.vm.conversion.neutral.NeutralExpression as E
import it.evadid.vm.naming.SourceNames

/** Module 5: how Java and Python write the shared built-ins and library calls, by theme ([[IntrinsicTheme]]), read by
  * [[ReadIntrinsicCalls]] and the binder, and written by the writers ([[spelling]]). Where several spellings mean the
  * same call, the first one in the table is the one written.
  */
private[vm] object IntrinsicSpellings {
  val themes: Seq[IntrinsicTheme] = Seq(OperatorIntrinsics, MathIntrinsics, TextIntrinsics, ConversionIntrinsics, ListIntrinsics, SetIntrinsics, DictIntrinsics,
    LibraryIntrinsics, InputIntrinsics, TurtleIntrinsics, SystemIntrinsics, ArduinoIntrinsics, RobotIntrinsics)

  private val namedThemes: Seq[NamedIntrinsicTheme] = themes.collect { case theme: NamedIntrinsicTheme => theme }

  /** The spellings reading rewrites to their meaning. Themes the binder reads by name ([[named]]) are read so where a
    * program calls them by name; Snap calls them by block (`turn`, `bubble`), which only this table names.
    */
  val all: Seq[IntrinsicSpelling] = themes.flatMap(theme =>
    theme.spellings.filter(spelling => !namedThemes.contains(theme) || spelling.language == AppLanguage.SnapLanguage))

  /** The shared function a call of `written` means in a theme the binder reads by name, in any language. */
  def named(written: String): Option[NamedIntrinsic] = namedThemes.iterator.flatMap(_.named(written)).nextOption()

  private val written: Seq[IntrinsicSpelling] = themes.flatMap(_.spellings)

  private val fields: Seq[IntrinsicField] = themes.flatMap(_.fields)

  private val unsupported: Seq[UnsupportedCall] = themes.flatMap(_.unsupported)

  private val resolutions: Seq[TypedResolution] = themes.flatMap(_.resolutions)

  /** The names built-ins take in `language`, which a program's own definitions do not share: its library's
    * ([[SourceNames.libraryNames]]), its constants' ([[IntrinsicField]]: Python's `pi`) and the names the binder reads
    * by name in every language: console output's ([[SystemIntrinsics.names]]: `print`, `println`) and the conversions'
    * ([[ConversionIntrinsics.names]]: `str`). Reading renames a program's own definition of one ([[ReadIntrinsicCalls]]),
    * so a call of such a name always means the built-in.
    */
  def reservedNames(language: ProgrammingLanguage): Set[String] =
    SourceNames.libraryNames.getOrElse(language, Set.empty) ++ fields.filter(_.language == language).flatMap(_.path.headOption) ++
      SystemIntrinsics.names ++ ConversionIntrinsics.names

  /** `name` as a program written in `language` spells it: a name reading renamed as a built-in's ([[reservedNames]]:
    * `len_`) without its underscore, as messages name it.
    */
  def asWritten(language: ProgrammingLanguage, name: String): String =
    SourceNames.keptApartFrom(name).filter(reservedNames(language)).getOrElse(name)

  /** What `use`, written in `language`, means by its operands' types: the first theme resolution that applies
    * ([[TypedResolution]]); none when the binder binds it as it is.
    */
  def resolve(language: ProgrammingLanguage, use: TypedUse): Option[Resolved] =
    resolutions.iterator.flatMap(_.resolve(language, use)).nextOption()

  /** How `language` writes the shared constant `meaning` (`pi`): the path of its first field ([[IntrinsicTheme.fields]]). */
  def fieldOf(language: ProgrammingLanguage, meaning: Seq[String]): Option[String] =
    fields.find(field => field.language == language && field.meaning == meaning).map(_.path.mkString("."))

  /** The constant `language` writes as the name or field `path`, if any ([[IntrinsicTheme.fields]]). */
  def field(language: ProgrammingLanguage, path: Seq[String]): Option[IntrinsicField] =
    fields.find(field => field.language == language && field.path == path)

  /** Standard calls known to have no shared semantics ([[IntrinsicTheme.unsupported]]). User declarations take
    * precedence in the front ends.
    */
  def unsupportedCall(language: ProgrammingLanguage, path: Seq[String]): Option[UnsupportedReason] =
    Option.when(unsupported.exists(call => call.language == language &&
      (if call.wholeModule then path.headOption == call.path.headOption && of(language, path).isEmpty else call.path == path)))(
      UnsupportedReason.NoSharedCall(path.mkString(".")))

  /** The methods a value of type `receiver` has in `language`, as the binder reads their calls by the themes' [[IntrinsicTheme.methods]]
    * (`CallBinding.instanceCall`): each name with its signature ([[IntrinsicTheme.signature]]), by name.
    */
  def methodsOf(language: ProgrammingLanguage, receiver: BeDataType): Vector[(String, BeFunctionSignature)] =
    themes.toVector.flatMap(theme => theme.methods.toVector.flatMap { case ((written, name, _), intrinsic) =>
      Option.when(written == language)(theme.signature(intrinsic, receiver).map(name -> _)).flatten
    }).sortBy((name, function) => (name, function.inputs.size))

  /** The method `language` writes the operation `intrinsic` with `arity` arguments as, read by the binder and written
    * by the writers ([[IntrinsicTheme.methodName]]).
    */
  def methodName(language: ProgrammingLanguage, intrinsic: BeIntrinsic, arity: Int): Option[String] =
    themes.iterator.flatMap(_.methodName(language, intrinsic, arity)).nextOption()

  /** The attributes a value of type `receiver` has in `language`, with their types: Java's `length` of a list or array
    * ([[ListIntrinsics.lengthAttribute]]).
    */
  def attributesOf(language: ProgrammingLanguage, receiver: BeDataType): Vector[(String, BeDataType)] =
    receiver match {
      case _: BeDataType.ListType => ListIntrinsics.lengthAttribute(language).toVector.map(_ -> BeDataType.Int)
      case _ => Vector.empty
    }

  /** The paths by which `language` calls the core library's functions (`len`, `abs`, `Math.sqrt`), each once: how it
    * spells them ([[spelling]]), Python's conversions and numeric functions without another spelling by their names
    * ([[CoreLibrary.namedFunctions]]) and Python's `len` ([[ListIntrinsics.lengthFunction]]); what a program can call
    * without declaring it, which editors complete ([[it.evadid.vm.conversion.views.MemberCompletion.names]]).
    */
  def calls(language: ProgrammingLanguage): Vector[Seq[String]] = {
    def spelled(functions: Seq[CoreLibrary.NamedFunction]) = functions.toVector.map((name, function) => name -> spelling(language, Seq(name), function.inputs.size))

    (spelled(CoreLibrary.builtinFunctionDefinitions).flatMap(_._2) ++
      spelled(CoreLibrary.namedFunctions).collect { case (name, None) if language == AppLanguage.Python => Seq(name) } ++
      ListIntrinsics.lengthFunction(language).map(Seq(_))).distinct
  }

  /** Whether `language` spells a built-in as a call of `path`, which reading reads through this table. */
  def spells(language: ProgrammingLanguage, path: Seq[String]): Boolean = of(language, path).nonEmpty

  /** The spellings of `language` for a call of `path`. */
  def of(language: ProgrammingLanguage, path: Seq[String]): Seq[IntrinsicSpelling] = all.filter(spelling => spelling.language == language && spelling.path == path)

  /** The neutral meaning of a call, if `language` spells a shared function so and `defined` (the program's own
    * functions and classes) does not shadow it.
    */
  def meaning(language: ProgrammingLanguage, path: Seq[String], arguments: Seq[NeutralExpression], defined: Set[String]): Option[NeutralExpression] =
    of(language, path).iterator.filter(_.shadowedBy.forall(!defined(_))).flatMap(_.read(arguments)).nextOption()

  /** How `language` writes a call of the shared function of `path` (`Seq("abs")`, `Seq("turtle", "pen_up")`) with
    * `arity` arguments: the path of the first spelling that means exactly that call ([[spelled]]).
    */
  def spelling(language: ProgrammingLanguage, path: Seq[String], arity: Int): Option[Seq[String]] = spelled(language, path, arity).map(_.path)

  /** The first spelling of `language` that means exactly a call of the shared function of `path` with `arity`
    * arguments, with its options (Snap's `sqrt of`).
    */
  def spelled(language: ProgrammingLanguage, path: Seq[String], arity: Int): Option[IntrinsicSpelling] = {
    val placeholders = Seq.tabulate(arity)(index => E.Name(s"argument$index"))
    written.find(spelling => spelling.language == language && spelling.arity.forall(_ == arity) &&
      spelling.meaning.of(placeholders).contains(E.Call(path, placeholders)))
  }

  /** The shared functions a call of `path`, or its constant, may mean in `language`. */
  def functions(language: ProgrammingLanguage, path: Seq[String]): Set[SharedFunction] =
    (named(path.mkString(".")).flatMap(function => function.intrinsic.map(SharedFunction(_, function.name.universalInterpretation()))) ++
      written.filter(spelling => spelling.language == language && spelling.path == path).flatMap(_.meaning.functions) ++
      field(language, path).map(_.meaning.mkString).flatMap(CoreLibrary.builtinFunctionsByName.get).flatMap(SharedFunction.of)).toSet

  /** The shared function name a call means, for analyses that see calls before the neutral layer (e.g. which libraries
    * a text uses).
    */
  def sharedName(language: ProgrammingLanguage, path: Seq[String], arity: Int): Option[String] =
    meaning(language, path, Seq.fill(arity)(E.NoneValue), Set.empty).collect { case E.Call(Seq(name), _) => name }
}
