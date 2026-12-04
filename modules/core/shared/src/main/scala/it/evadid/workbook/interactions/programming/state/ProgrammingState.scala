package it.evadid.workbook.interactions.programming.state

import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel
import it.evadid.vm.conversion.snapcode.BeToSnap
import it.evadid.core.datastructures.language.AppLanguage.{EvaLanguage, Java, Python, SnapLanguage, ProgrammingLanguage}
import it.evadid.vm.simulation.turtle.{TurtleProgramAnalysis, TurtleCommandExecutionInfo}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{TurtleDrawingPolicy, TurtleGradingLogic, TurtleGraphic}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.workbook.interactions.programming.*
import it.evadid.workbook.interactions.programming.state.snap.SnapGeneratedImages
import it.evadid.vm.conversion.snapmodelxml.SnapModelToXml.*
import it.evadid.distribution.clients.ExecutionClient
import it.evadid.distribution.command.ExecutionCommand
import it.evadid.distribution.commandTypes.WorkerCommands
import it.evadid.distribution.commandTypes.WorkerCommands.RunPythonResult
import it.evadid.util.logging.BasicLogger
import scala.concurrent.{ExecutionContext, Future}
import upickle.default.*
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.dependencies.KnownDependencies.given
import it.evadid.vm.code.defining.BeDependency

/** The source representation currently edited by a programming exercise.
  *
  * A state is self-contained: its [[availableDependencies]] are the libraries its library calls bind to, given when
  * text becomes a state (the exercise's, or none) and kept by edits and conversions, so they remain known while the
  * program does not compile; nothing else gives the program its meaning. A language state also carries its
  * [[ProgrammingStateMetaInformation]]; the `BeExpression` state carries none.
  */
sealed trait ProgrammingState {
  /** The libraries this program depends on: its calls of their functions bind to them. */
  def availableDependencies: Set[BeDependency]

  /** This program, also using `added`. */
  def withDependencies(added: Set[BeDependency]): ProgrammingState = this match {
    case state: ProgrammingStateBeExpression => state.copy(availableDependencies = state.availableDependencies ++ added)
    case state: ProgrammingStateSnapScalaModel => state.copy(metaInformation = state.metaInformation.copy(
      availableDependencies = state.availableDependencies ++ added))
    case state: ProgrammingStateInternalRepresentation => state.copy(raw = state.raw.copy(dependencies = state.availableDependencies ++ added))
  }

  /** This program as the shared tree ([[it.evadid.vm.conversion.ProgrammingStateConverter.toBeExpression]], read once
    * per program or Snap project); a program that does not read throws its failure. Calls into libraries it does not
    * depend on are its unknown dependency.
    */
  def toBeExpression: ProgrammingStateBeExpression = it.evadid.vm.conversion.ProgrammingStateConverter.toBeExpression(this).orThrow
  /** Java source text of this state ([[toJavaState]]). */
  def toJavaCode: String = toJavaState.text
  /** Python source text of this state ([[toPythonState]]). */
  def toPythonCode: String = toPythonState.text
  /** Snap project XML of this state ([[toSnapScalaModel]]). */
  def toSnapXml: String = toSnapScalaModel.projectXml
  /** The Snap project of this state: a Snap state itself, otherwise its conversion. */
  def toSnapScalaModel: ProgrammingStateSnapScalaModel = in(SnapLanguage) { case state: ProgrammingStateSnapScalaModel => state }
  /** This program as a Java state: a Java state itself, otherwise its conversion. */
  def toJavaState: ProgrammingStateInternalRepresentation = in(Java) { case state: ProgrammingStateInternalRepresentation => state }
  /** This program as a Python state: a Python state itself, otherwise its conversion. */
  def toPythonState: ProgrammingStateInternalRepresentation = in(Python) { case state: ProgrammingStateInternalRepresentation => state }

  /** This program in `language` as that language's state: itself in its own language, otherwise
    * [[it.evadid.vm.conversion.ProgrammingStateConverter.convertToLanguage]] (kept per state), whose failure it throws.
    */
  private def in[S](language: ProgrammingLanguage)(state: PartialFunction[ProgrammingState, S]): S =
    state(if language == associatedLanguage then this else it.evadid.vm.conversion.ProgrammingStateConverter.convertToLanguage(this, language).orThrow)

  def associatedLanguage: ProgrammingLanguage = this match {
    case _: ProgrammingStateSnapScalaModel => SnapLanguage
    case state: ProgrammingStateInternalRepresentation => state.raw.modules.head.format.kind.language
    case _: ProgrammingStateBeExpression => EvaLanguage
  }
}

/** A program in a language's own source: Java, Python or Snap, with the meta information its conversions need. */
sealed trait ProgrammingLanguageState extends ProgrammingState {
  def metaInformation: ProgrammingStateMetaInformation
  def availableDependencies: Set[BeDependency] = metaInformation.availableDependencies
}

object ProgrammingState {
  /** The explicit state of `rawString` written in `language`, converter 1
    * ([[it.evadid.vm.conversion.ProgrammingStateConverter.readState]], which keeps the reading's diagnostics): Java and
    * Python its internal representation, read by the language's parse step, Snap XML its project model (blank XML the
    * empty project). Its dependencies are `dependencies`, the text's context (e.g. the exercise's): text without a
    * context has none, and calls of a library it does not depend on are its unknown dependency
    * ([[it.evadid.vm.conversion.ProgrammingStateConverter.calledLibraries]] reports them).
    * @throws it.evadid.vm.code.errors.ProgrammingConversionException for unreadable Snap XML and a language without a
    *   programming state
    */
  def fromRaw(rawString: String, language: ProgrammingLanguage, dependencies: Set[BeDependency] = Set.empty): ProgrammingState =
    it.evadid.vm.conversion.ProgrammingStateConverter.readState(rawString, language, dependencies).orThrow

  // The current wire schema, derived from typed payloads; Java and Python are always written as their internal
  // representation.
  private enum Payload derives ReadWriter {
    @upickle.implicits.key("SnapModel")
    case SnapModel(value: ProgrammingStateSnapScalaModel)
    @upickle.implicits.key("InternalRepresentation")
    case InternalRepresentation(value: ProgrammingStateInternalRepresentation)
    @upickle.implicits.key("Expression")
    case Expression(value: ProgrammingStateBeExpression)
  }
  /** Writes the current schema; reads it, or else an answer written by the version deployed for the GdP course
    * ([[GdpDeployedData]], the persisted-data policy's single exception).
    */
  given ReadWriter[ProgrammingState] =
    readwriter[ujson.Value].bimap(state => writeJs(state match {
      case value: ProgrammingStateSnapScalaModel => Payload.SnapModel(value)
      case value: ProgrammingStateInternalRepresentation => Payload.InternalRepresentation(value)
      case value: ProgrammingStateBeExpression => Payload.Expression(value)
    }), json => scala.util.Try(read[Payload](json)).fold(failure => GdpDeployedData.programmingState(json).getOrElse(throw failure), {
      case Payload.SnapModel(value) => value
      case Payload.InternalRepresentation(value) => value
      case Payload.Expression(value) => value
    }))

  lazy val serializer: it.evadid.core.util.io.Serializer[ProgrammingState] =
    it.evadid.core.util.io.Serializer.fromUpickleJson

}

@upickle.implicits.key("ProgrammingStateBeExpression")
final case class ProgrammingStateBeExpression(expression: BeExpression, availableDependencies: Set[BeDependency])
    extends ProgrammingState derives ReadWriter {
  /** Definitions the program calls without defining them and without a configured dependency providing them. */
  lazy val unknownDependency: Option[it.evadid.vm.code.defining.BeUnknownDependency] =
    it.evadid.vm.conversion.dependencies.UnknownDependencies.of(expression)
  /** The first class the program defines with the name of a class of a library it depends on, and that library: calls of
    * the name would be ambiguous, so reading such a state fails
    * ([[it.evadid.vm.conversion.ProgrammingStateConverter.toBeExpression]]).
    */
  lazy val libraryClassConflict: Option[(it.evadid.vm.code.defining.BeDefineClass, BeDependency)] = {
    val libraries = availableDependencies.flatMap(dependency =>
      dependency.definedClasses.map(_.name.universalInterpretation() -> dependency)).toMap
    expression.subtree.collectFirst {
      case owner: it.evadid.vm.code.defining.BeDefineClass if libraries.contains(owner.name.universalInterpretation()) =>
        owner -> libraries(owner.name.universalInterpretation())
    }
  }
  lazy val turtleCommandSites = TurtleProgramAnalysis.commandSites(expression)
  lazy val turtleCommandExecutionInfo: TurtleCommandExecutionInfo[Double] = TurtleCommandExecutionInfo(
    programExecution.moduleCommands(it.evadid.vm.modules.BeModules.Turtle), turtleCommandSites, programExecution.status)
  /** The drawing of the completed commands; its trace is computed once for all comparisons. */
  lazy val turtleGraphic: TurtleGraphic = TurtleGraphic(turtleCommandExecutionInfo.completedCommands)
  private lazy val turtleComparisons =
    it.evadid.core.datastructures.storage.AsyncDataCache[(TurtleGraphic, TurtleDrawingPolicy), TurtleGradingLogic.TurtleGraphicComparison](
      it.evadid.util.logging.derived.ConsoleLogger("TurtleComparisons"),
      it.evadid.core.datastructures.storage.SyncCacheFunction((expected, policy) =>
        TurtleGradingLogic.compare(turtleGraphic, expected, policy)))

  /** Graders and previews of the same target share one comparison of this immutable state; its line matching is lazy
    * and runs once.
    */
  def turtleComparison(expected: TurtleGraphic, policy: TurtleDrawingPolicy): TurtleGradingLogic.TurtleGraphicComparison =
    turtleComparisons.tryLoadingSync((expected, policy))(using scala.concurrent.ExecutionContext.global).get
  /** The startup run. */
  lazy val programExecution: it.evadid.vm.simulation.ProgramExecution = execute()

  /** The commands `module`'s functions executed in the startup run, e.g. `moduleCommands(BeModules.Turtle)`. */
  def moduleCommands[C](module: it.evadid.vm.modules.BeModule[C]): List[C] = programExecution.moduleCommands(module)

  def execute(entry: it.evadid.vm.simulation.ProgramEntry = it.evadid.vm.simulation.ProgramEntry.Startup,
      limits: it.evadid.vm.simulation.turtle.TurtleExecutionLimits = it.evadid.vm.simulation.turtle.TurtleExecutionLimits()
  ): it.evadid.vm.simulation.ProgramExecution =
    it.evadid.vm.simulation.BeProgramInterpreter.run(expression, entry, limits)

  override val toString: String = s"ProgrammingStateBeExpression(${expression.toString.take(300)})"
  /** Hashed once: conversions are cached per state ([[it.evadid.vm.conversion.ProgrammingStateConverter.convertToLanguage]]),
    * and a block answer's tree is large.
    */
  override lazy val hashCode: Int = scala.util.hashing.MurmurHash3.productHash(this)

}


object ProgrammingStateBeExpression {
  /** `expression` with the dependencies it calls into ([[KnownDependencies.requiredBy]]) and `dependencies`. */
  def of(expression: BeExpression, dependencies: Set[BeDependency] = Set.empty): ProgrammingStateBeExpression =
    ProgrammingStateBeExpression(expression, dependencies ++ KnownDependencies.requiredBy(expression))
}

/** Full Snap project state. Converting representations preserves native project XML.
  * Executing or translating this state still uses the existing checked subset converters. Its meta information is an
  * attribute, as for the other languages; its project XML ([[projectXml]]) also holds it in the scene header
  * ([[it.evadid.vm.conversion.snapexpression.SnapMetaHeader]]), so the native editor keeps it.
  */
@upickle.implicits.key("ProgrammingStateSnapScalaModel")
final case class ProgrammingStateSnapScalaModel(
    model: snap.SnapScalaModel.Document,
    metaInformation: SnapStateMetaInformation
) extends ProgrammingLanguageState {
  def persistent: ProgrammingStateSnapScalaModel = copy(model = model.withoutGeneratedImages)
  def meaningfullyEquals(other: ProgrammingStateSnapScalaModel): Boolean =
    metaInformation == other.metaInformation && model.meaningfullyEquals(other.model)
  /** This project edited to `edited` (by Snap's editor): read with this state's meta information, which keeps the
    * entries of the variables and blocks the project still has; new project variables are the program's.
    */
  def withModel(edited: snap.SnapScalaModel.Document): ProgrammingStateSnapScalaModel =
    scala.util.Try(it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchModelMapper.toProject(edited)).toOption.fold(copy(model = edited)) { project =>
      val variables = project.variables.map(_.name.trim).toSet
      // A block's entry is under its name, or its name and number of inputs for overloads.
      val blocks = project.customDefinitions.flatMap { definition =>
        val name = snap.SnapTurtleCatalog.pythonNameFromCustomSpec(definition.spec)
        Seq(name, it.evadid.vm.conversion.snapexpression.SnapMetaHeader.functionKey(name,
          math.max(definition.inputs.size, snap.SnapTurtleCatalog.arityFromSpec(definition.spec)), overloaded = true))
      }.toSet
      ProgrammingStateSnapScalaModel(edited, metaInformation.copy(variables = metaInformation.variables.filter((name, _) => variables(name)),
        functions = metaInformation.functions.filter((name, _) => blocks(name)))).resolved
    }

  /** This state with its name conflicts resolved ([[it.evadid.vm.conversion.snapexpression.SnapNameConflicts]]). */
  private def resolved: ProgrammingStateSnapScalaModel = {
    // A project the reader cannot map (unfinished, or with unknown content) keeps its names, as its conversion fails anyway.
    val (model, meta) = scala.util.Try(it.evadid.vm.conversion.snapexpression.SnapNameConflicts.resolved(this.model, metaInformation))
      .getOrElse(this.model -> metaInformation)
    ProgrammingStateSnapScalaModel(model, meta)
  }

  /** The project's XML, its scene header holding this state's meta information; a project whose header already holds
    * its libraries, variables and blocks (or which needs none) stays as it is.
    */
  lazy val projectXml: String = {
    val header = it.evadid.vm.conversion.snapexpression.SnapMetaHeader.of(model).getOrElse(SnapStateMetaInformation(Set.empty))
    if header.availableDependencies == metaInformation.availableDependencies && header.variables == metaInformation.variables &&
      header.functions == metaInformation.functions then model.toXml
    else it.evadid.vm.conversion.snapexpression.SnapMetaHeader.withMeta(model, metaInformation).toXml
  }
}

object ProgrammingStateSnapScalaModel {
  lazy val empty: ProgrammingStateSnapScalaModel = fromModel(BeToSnap.empty)
  lazy val mini: ProgrammingStateSnapScalaModel = fromModel(BeToSnap.mini)

  /** The project model of Snap XML, as Snap's editor saved it; unreadable XML fails. */
  def model(xml: String): snap.SnapScalaModel.Document =
    it.evadid.vm.conversion.ProgrammingStateConverter.snapDocument(xml).fold(failure => throw failure.unparsable(), identity)

  /** Raw Snap XML to its project state, the one converter for Snap text; blank XML is the [[empty]] project, unreadable
    * XML fails. Its meta information is what the scene header holds; without it, every project variable is the
    * program's and numbers are `float`. Its dependencies are `dependencies`, the project's context (e.g. the exercise's).
    */
  def fromRaw(xml: String, dependencies: Set[BeDependency] = Set.empty): ProgrammingStateSnapScalaModel =
    if xml.trim.isEmpty then empty.withDependencies(dependencies).asInstanceOf[ProgrammingStateSnapScalaModel]
    else fromModel(model(xml), dependencies)

  /** A project model to its state, its meta information read from its scene header (see [[fromRaw]]). */
  private def fromModel(parsed: snap.SnapScalaModel.Document, dependencies: Set[BeDependency] = Set.empty): ProgrammingStateSnapScalaModel = {
    val header = it.evadid.vm.conversion.snapexpression.SnapMetaHeader.of(parsed).getOrElse(SnapStateMetaInformation(Set.empty))
    ProgrammingStateSnapScalaModel(parsed, header.copy(availableDependencies = header.availableDependencies ++ dependencies)).resolved
  }

  /** Converter 3 for Snap: `program` as a Snap project, with the meta information its structure implies
    * ([[it.evadid.vm.conversion.ProgrammingStateConverter.toSnapDocument]]).
    * @throws it.evadid.vm.code.errors.ProgrammingConversionException for programs without a Snap form
    */
  def of(program: ProgrammingStateBeExpression, humanLanguage: it.evadid.core.datastructures.language.AppLanguage.HumanLanguage =
      it.evadid.core.datastructures.language.AppLanguage.English): ProgrammingStateSnapScalaModel = {
    val (model, meta) = it.evadid.vm.conversion.ProgrammingStateConverter.toSnapDocument(program, humanLanguage).toEither
      .fold(error => throw error, identity)
    ProgrammingStateSnapScalaModel(model, meta)
  }

  @upickle.implicits.key("Saved")
  private case class Saved(model: snap.SnapScalaModel.Document, metaInformation: SnapStateMetaInformation) derives ReadWriter
  given ReadWriter[ProgrammingStateSnapScalaModel] = upickle.default.readwriter[Saved].bimap(
    state => Saved(state.model.withoutGeneratedImages, state.metaInformation),
    saved => ProgrammingStateSnapScalaModel(saved.model.withoutGeneratedImages, saved.metaInformation))
}

/** A Java or Python program as THE answer state of its language: its text ([[raw]], Layer 0: one module with its meta
  * information, and the program's libraries) and, derived from it by the frontend's cached parse step, its Parsed layer
  * ([[parsed]]). Equal texts, meta information and libraries are equal states; only [[raw]] is persisted.
  *
  * Its three converters are the pipeline's: text to state is the parse step
  * ([[it.evadid.vm.conversion.ProgrammingStateConverter.readState]]), state to `BeExpression` the rest of the reading
  * route ([[it.evadid.vm.conversion.ProgrammingStateConverter.read]]), and `BeExpression` to state the language's writer
  * followed by the parse step ([[ProgrammingStateInternalRepresentation.of]]).
  *
  * The structure editors edit it as owners ([[it.evadid.vm.editing.text.ProgramOwners]]: classes, Python's module);
  * their drafts stay in the editor until committed ([[it.evadid.vm.editing.commits.ProgramCommits]]).
  */
final case class ProgrammingStateInternalRepresentation(raw: it.evadid.vm.conversion.project.RawProgram) extends ProgrammingLanguageState {
  require(raw.modules.size == 1 && Set(Java, Python)(raw.modules.head.format.kind.language),
    "An internal representation is one Java or Python module.")
  import ProgrammingStateInternalRepresentation.Owners

  override def availableDependencies: Set[BeDependency] = raw.dependencies

  /** What the text cannot show: Java's libraries; Python's libraries and the visibilities its names cannot show. */
  override def metaInformation: ProgrammingStateMetaInformation =
    if associatedLanguage == Java then JavaStateMetaInformation(raw.dependencies)
    else PythonStateMetaInformation(raw.dependencies, raw.modules.head.meta.visibilities)

  /** The program text. */
  def text: String = raw.modules.head.text

  /** The Parsed layer of [[text]], read by the language's parse step (cached per text). */
  lazy val parsed: it.evadid.vm.conversion.ParsedProgram = it.evadid.vm.conversion.ProgrammingStateConverter.parse(raw).orThrow

  /** The text as the owners the structure editors edit, in program order. */
  lazy val owners: Owners = it.evadid.vm.editing.text.ProgramOwners.of(parsed, text)

  /** The classes: Java's owners; Python's owners without the module. */
  def definedClasses: scala.collection.immutable.VectorMap[BeEntityName, String] =
    scala.collection.immutable.VectorMap.from(owners.filterNot(_._1 == it.evadid.vm.editing.text.PythonMethodEditing.module))

  /** Python's module code: the text besides its classes; empty for Java. */
  def mainScript: String = owners.find(_._1 == it.evadid.vm.editing.text.PythonMethodEditing.module).fold("")(_._2)

  /** This program with its text replaced by `edited`, read as raw text keeping the meta information and libraries. */
  def withText(edited: String): ProgrammingStateInternalRepresentation =
    ProgrammingStateInternalRepresentation.fromRaw(edited, associatedLanguage, availableDependencies, raw.modules.head.meta)

  /** This program with its owners replaced by `edited`, each where it was read from, the rest of the text as written
    * ([[it.evadid.vm.editing.text.ProgramOwners.written]]): the meta information and libraries stay.
    */
  def withOwners(edited: Owners): ProgrammingStateInternalRepresentation =
    ProgrammingStateInternalRepresentation(raw.copy(modules = Vector(raw.modules.head.copy(
      text = it.evadid.vm.editing.text.ProgramOwners.written(parsed, text, edited).text))))

  /** This Python program with its module code's definitions moved above its script statements where its module code
    * sits on both sides of a class and that changes the text ([[it.evadid.vm.editing.text.ProgramOwners.inDefinitionOrder]]),
    * as an editor saves it once on opening; `None` otherwise.
    */
  def inDefinitionOrder: Option[ProgrammingStateInternalRepresentation] =
    it.evadid.vm.editing.text.ProgramOwners.inDefinitionOrder(parsed, text).map(ordered =>
      ProgrammingStateInternalRepresentation(raw.copy(modules = Vector(raw.modules.head.copy(text = ordered)))))

  /** This program with the classes `classes` (Python's module code stays). */
  def withClasses(classes: Iterable[(BeEntityName, String)]): ProgrammingStateInternalRepresentation =
    withOwners(classes.toVector ++ owners.filter(_._1 == it.evadid.vm.editing.text.PythonMethodEditing.module))

  /** This program with `fullFunctionDefinition`, a function's whole source, as the function `functionName` of its start:
    * Java's method of the class holding the program's start ([[it.evadid.vm.editing.text.ProgramEntryPoint]], `Main`
    * without one), replacing the method of that name and parameter list, or the only one of that name (other than
    * `main`), else added at the class's end; Python's module function, replacing the function of that name, else added
    * before the module code's statement that starts the program's main (`main()`, `Main.main()` or the main guard
    * holding it, [[it.evadid.vm.conversion.ProgrammingStateConverter.mainEntries]]), or at its end. The meta
    * information stays.
    * @throws IllegalArgumentException when `fullFunctionDefinition` is no function named `functionName`
    */
  def mergeInto(functionName: String, fullFunctionDefinition: String): ProgrammingStateInternalRepresentation =
    if associatedLanguage == Java then mergeIntoJava(functionName, fullFunctionDefinition)
    else mergeIntoPython(functionName, fullFunctionDefinition)

  private def mergeIntoJava(functionName: String, fullFunctionDefinition: String): ProgrammingStateInternalRepresentation = {
    import it.evadid.vm.conversion.layer.SourceText
    val incoming = it.evadid.vm.conversion.ProgrammingStateConverter.source(s"class Merged {\n${fullFunctionDefinition.trim}\n}", Java).declarations.allFunctions
      .filter(_.name == functionName) match {
      case Vector(function) => function
      case _ => throw IllegalArgumentException(s"The definition is not one method $functionName.")
    }
    val main = BeEntityName.fromCodeString("Main")
    val ownerName = it.evadid.vm.editing.text.ProgramEntryPoint.java(this) match {
      case it.evadid.vm.editing.text.ProgramEntryPoint.Java.Method(name, _) => name
      case it.evadid.vm.editing.text.ProgramEntryPoint.Java.Class(name) => name
      case it.evadid.vm.editing.text.ProgramEntryPoint.Java.Whole => main
    }
    val source = definedClasses.getOrElse(ownerName, "public class Main {\n}")
    val owner = it.evadid.vm.editing.text.JavaMethodEditing.discover(source).headOption
      .getOrElse(throw IllegalArgumentException(s"The class ${ownerName.spelling(it.evadid.core.datastructures.language.AppLanguage.English)} is unfinished."))
    val named = owner.functions.filter(_.name == functionName)
    val replaced = named.find(it.evadid.vm.editing.text.JavaMethodEditing.sameParameters(_, incoming))
      .orElse(named match {
        case Vector(only) if functionName != "main" => Some(only)
        case _ => None
      })
    val draft = SourceText.dedent(fullFunctionDefinition)
    val merged = replaced match {
      case Some(function) =>
        val start = SourceText.indentationStart(source, function.span.start)
        val indent = source.substring(start, function.span.start)
        source.substring(0, start) + draft.linesIterator.map(line => if line.isEmpty then "" else indent + line).mkString("\n") +
          source.substring(function.span.end)
      case None =>
        val brace = owner.body.end
        val before = source.substring(0, brace).reverse.dropWhile(_.isWhitespace).reverse
        val separator = if owner.members.isEmpty then "\n" else "\n\n"
        before + separator + SourceText.indent(draft) + "\n" + source.substring(brace)
    }
    val classes = definedClasses
    withClasses(if classes.contains(ownerName) then classes.toVector.map((name, code) => name -> (if name == ownerName then merged else code))
      else classes.toVector :+ (ownerName -> merged))
  }

  private def mergeIntoPython(functionName: String, fullFunctionDefinition: String): ProgrammingStateInternalRepresentation = {
    import it.evadid.vm.conversion.layer.SourceText
    val draft = SourceText.dedent(fullFunctionDefinition)
    require(it.evadid.vm.editing.text.PythonMethodEditing.functions(draft, moduleScope = true).map(_.name) == Vector(functionName),
      s"The definition is not one function $functionName.")
    val script = it.evadid.vm.editing.text.PythonMethodEditing.functions(mainScript, moduleScope = true).find(_.name == functionName) match {
      case Some(function) =>
        // The function's span ends with its last line's break, which stays.
        val replaced = mainScript.substring(function.span.start, function.span.end)
        mainScript.substring(0, function.span.start) + draft + replaced.drop(replaced.stripTrailing.length) + mainScript.substring(function.span.end)
      case None =>
        import it.evadid.vm.conversion.ProgrammingStateConverter
        val startsMain = ProgrammingStateConverter.mainEntries(raw).toOption.exists(_.nonEmpty)
        // Then the module code's last statement besides comments and imports starts it: the call, or the main guard.
        val start = if !startsMain then None else ProgrammingStateConverter.source(mainScript, Python).statements.lastOption.map(_.start)
        start.fold((mainScript.stripTrailing + "\n\n" + draft).trim + "\n")(offset =>
          (mainScript.substring(0, offset).stripTrailing + "\n\n" + draft + "\n\n" + mainScript.substring(offset)).trim + "\n")
    }
    withOwners(definedClasses.toVector :+ (it.evadid.vm.editing.text.PythonMethodEditing.module -> script))
  }

  /** Execute this Python program on the supplied worker client, preserving stdout/stderr on the console.
    * Turtle operations print their calls; they do not create a drawing window.
    */
  def startExecution()(using client: ExecutionClient, ec: ExecutionContext): Future[RunPythonResult] = {
    require(associatedLanguage == Python, "Only Python programs run directly.")
    val request = WorkerCommands.RunPythonRequest(text, turtleCalls = it.evadid.vm.simulation.python.PythonTurtleCalls.Logged)
    val command = ExecutionCommand(WorkerCommands.runPython.name, upickle.default.writeJs(request))
    val logger = BasicLogger()
    client.executeResponse(logger, command).map { response =>
      response.result match {
        case Right(encoded) =>
          val result = encoded.getAs[RunPythonResult]
          print(result.stdout)
          Console.err.print(result.stderr)
          result
        case Left(error) =>
          print(response.additionalOutput.loggerOut)
          Console.err.print(response.additionalOutput.loggerError)
          throw error
      }
    }
  }

  override def toString: String = text
}

object ProgrammingStateInternalRepresentation {
  type Owners = Vector[(BeEntityName, String)]

  /** The kind a text of `language` is read as. */
  def kind(language: ProgrammingLanguage): it.evadid.vm.conversion.project.SourceKind = language match {
    case Java => it.evadid.vm.conversion.project.SourceKind.JavaCompilationUnit
    case Python => it.evadid.vm.conversion.project.SourceKind.PythonModule
    case other => throw IllegalArgumentException(s"$other source has no internal representation.")
  }

  /** `text` in `language` as its program's only module, with `meta` and `dependencies`; nothing is read. */
  def single(language: ProgrammingLanguage, text: String, dependencies: Set[BeDependency],
      meta: it.evadid.vm.conversion.project.ModuleMeta = it.evadid.vm.conversion.project.ModuleMeta.empty): ProgrammingStateInternalRepresentation = {
    import it.evadid.vm.conversion.project.*
    ProgrammingStateInternalRepresentation(RawProgram(Vector(RawModule(ModuleId.forKind(kind(language)),
      ModuleFormat(kind(language), ModuleEncoding.Source), text, meta)), dependencies))
  }

  /** The empty program of `language`. */
  def empty(language: ProgrammingLanguage): ProgrammingStateInternalRepresentation = single(language, "", Set.empty)

  /** Converter 1 for Java and Python: raw text read by the language's parse step as the only module with `meta`
    * ([[it.evadid.vm.conversion.ProgrammingStateConverter.readState]], which also keeps the reading's warnings).
    * @throws IllegalArgumentException for another language
    */
  def fromRaw(text: String, language: ProgrammingLanguage, dependencies: Set[BeDependency] = Set.empty,
      meta: it.evadid.vm.conversion.project.ModuleMeta = it.evadid.vm.conversion.project.ModuleMeta.empty): ProgrammingStateInternalRepresentation =
    it.evadid.vm.conversion.ProgrammingStateConverter.readState(text, language, dependencies, meta).orThrow match {
      case state: ProgrammingStateInternalRepresentation => state
      case _ => throw IllegalArgumentException(s"$language source has no internal representation.")
    }

  private lazy val emptyPrograms: Map[ProgrammingLanguage, String] = Seq(Java, Python).map(language =>
    language -> of(ProgrammingStateBeExpression.of(it.evadid.vm.BeProgram.empty.fullProgram), language).text).toMap

  /** The text of the empty program written in `language`, which a blank text reads as: Java's `Main` class with an
    * empty entry point, Python's entry function, called at the end.
    */
  def emptyProgramText(language: ProgrammingLanguage): String = emptyPrograms(language)

  /** Converter 3 for Java and Python (D2): `program` written as `language`'s module text with its module meta
    * ([[it.evadid.vm.conversion.ProgrammingStateConverter.writtenModule]]), names spelled in `humanLanguage`, keeping the
    * program's libraries; its tree is the parse step's.
    */
  def of(program: ProgrammingStateBeExpression, language: ProgrammingLanguage,
      humanLanguage: it.evadid.core.datastructures.language.AppLanguage.HumanLanguage =
        it.evadid.core.datastructures.language.AppLanguage.English): ProgrammingStateInternalRepresentation = {
    val (text, meta) = it.evadid.vm.conversion.ProgrammingStateConverter.writtenModule(program, language, humanLanguage).orThrow
    single(language, text, program.availableDependencies, meta)
  }

  /** Persisted as its Layer 0 program (D1): module paths, kinds, texts and meta information, and the libraries. The tree
    * is read again by the cached parse step.
    */
  private final case class SavedModule(path: it.evadid.vm.conversion.project.ModuleId, kind: it.evadid.vm.conversion.project.SourceKind,
      text: String, meta: it.evadid.vm.conversion.project.ModuleMeta = it.evadid.vm.conversion.project.ModuleMeta.empty) derives ReadWriter
  private final case class Saved(modules: Vector[SavedModule], dependencies: Set[BeDependency]) derives ReadWriter

  given ReadWriter[ProgrammingStateInternalRepresentation] = upickle.default.readwriter[Saved].bimap(
    state => Saved(state.raw.modules.map(module => SavedModule(module.id, module.format.kind, module.text, module.meta)), state.raw.dependencies),
    saved => {
      import it.evadid.vm.conversion.project.*
      ProgrammingStateInternalRepresentation(RawProgram(saved.modules.map(module =>
        RawModule(module.path, ModuleFormat(module.kind, ModuleEncoding.Source), module.text, module.meta)), saved.dependencies))
    })
}
