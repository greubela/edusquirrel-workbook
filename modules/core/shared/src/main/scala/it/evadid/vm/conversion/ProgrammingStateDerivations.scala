package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, ProgrammingConversionException, ProgrammingConversionKind}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.printing.ModuleLayout
import it.evadid.vm.parsing.source.{JavaSource, PythonSource, SourceParsing, SyntaxFailure}
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.conversion.layer.{PipelineDiagnostic, PipelineDiagnosticKind, PipelineLayer, PipelineMessage, PipelineResult, PipelineStepInfo, StepResult}
import it.evadid.vm.conversion.writing.LanguageWriter
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ModuleId, ModuleMeta, RawModule, RawProgram, SourceKind}
import it.evadid.vm.conversion.snapmodelxml.SnapModelToXml.*
import it.evadid.workbook.interactions.programming.state.*

/** Owned by one immutable state and the environment it is read in. Views and graders share its parsing and
  * projections. Library calls bind only to the libraries `environment` provides ([[dependencies.ProgrammingEnvironment]]).
  */
final class ProgrammingStateDerivations private[evadid](source: ProgrammingState, environment: dependencies.ProgrammingEnvironment) {
  /** The Java text of this state, read by the parsing pipeline ([[SourceParsing]]). */
  lazy val javaSource: JavaSource = SourceParsing.parse(javaCode, SourceLanguage.Java)

  /** The Python text of this state, read by the parsing pipeline ([[SourceParsing]]). */
  lazy val pythonSource: PythonSource = SourceParsing.parse(pythonCode, SourceLanguage.Python)

  /** A text state as Layer 0, read through [[ProgrammingStateConverter.read]]: Java's text as one compilation unit,
    * Python's as one module (its classes printed first), with the visibilities Python cannot show as the module's meta
    * information. None for other states.
    */
  private lazy val raw: Option[RawProgram] = {
    def single(kind: SourceKind, text: String, meta: ModuleMeta) =
      RawProgram(Vector(RawModule(ModuleId.forKind(kind), ModuleFormat(kind, ModuleEncoding.Source), text, meta)), source.availableDependencies)
    source match {
      case _: ProgrammingStateJavaStructured => Some(single(SourceKind.JavaCompilationUnit, javaCode, ModuleMeta.empty))
      case value: ProgrammingStatePythonStructured =>
        Some(single(SourceKind.PythonModule, value.toString, ModuleMeta(visibilities = value.metaInformation.visibilities)))
      case _ => None
    }
  }

  /** The text state read to the shared tree, with the patterns reading applied and the bound parts' origins. */
  private lazy val reading: Option[PipelineResult[ReadProgram]] = raw.map(ProgrammingStateConverter.read(_, environment))

  /** Converter 2, state to BeExpression, through the conversion API: text states by their languages' frontends, Snap
    * projects by Snap's. The expression keeps the state's dependencies.
    */
  lazy val expression: ProgrammingStateBeExpression = withoutOwnLibraryClasses(source match {
    case value: ProgrammingStateBeExpression => value
    case value: ProgrammingStateSnapScalaModel =>
      ProgrammingStateBeExpression.of(ProgrammingStateConverter.readSnap(value.model, value.metaInformation, environment).orThrow, value.availableDependencies)
    case _ => reading.get.orThrow.program
  })

  /** A program whose state depends on a library cannot define a class of that library's name (its own `Turtle` next to
    * the turtle module): calls of the name would be ambiguous. Library classes are not part of the program's tree.
    */
  private def withoutOwnLibraryClasses(program: ProgrammingStateBeExpression): ProgrammingStateBeExpression = {
    val libraryClasses = program.availableDependencies.flatMap(dependency => dependency.definedClasses.map(_.name.universalInterpretation() -> dependency))
      .toMap
    program.expression.subtree.collectFirst {
      case owner: it.evadid.vm.code.defining.BeDefineClass if libraryClasses.contains(owner.name.universalInterpretation()) => owner
    }.foreach { owner =>
      throw it.evadid.vm.code.errors.ProgrammingConversionException.unsupported(
        s"The class ${owner.name.spelling(it.evadid.core.datastructures.language.AppLanguage.English)} conflicts with the library " +
          s"${libraryClasses(owner.name.universalInterpretation()).structureName.spelling(it.evadid.core.datastructures.language.AppLanguage.English)}" +
          " this program uses; rename the program's own class.")
    }
    program
  }
  /** The patterns converter 2 applies while reading this state's text (`toString`), each located in that text: what
    * switching to another editor or language changes. Empty for other states and for text that does not convert.
    */
  lazy val appliedPatterns: Vector[it.evadid.vm.conversion.layer.AppliedPattern] = source match {
    case _: ProgrammingStateJavaStructured | _: ProgrammingStatePythonStructured => reading.flatMap(_.toOption).toVector.flatMap(_.appliedPatterns)
    case _ => Vector.empty
  }

  /** Python source text: a Python state's own text, otherwise printed from [[expression]]. */
  lazy val pythonCode: String = source match {
    case value: ProgrammingStatePythonStructured => value.toString
    case _ => pythonStructured.toString
  }
  /** Java source text: a Java state's own text, otherwise printed from [[expression]]. */
  lazy val javaCode: String = source match {
    case value: ProgrammingStateJavaStructured => value.toString
    case _ => javaStructured.toString
  }
  /** Snap project XML: a Snap state's own project, otherwise generated from [[expression]]. */
  lazy val snapXml: String = source match {
    case value: ProgrammingStateSnapScalaModel => value.projectXml
    case _ => snapModel.fold(error => throw error, _.projectXml)
  }
  /** Converter 3, BeExpression to a language: [[ProgrammingStateJavaStructured.of]], [[ProgrammingStatePythonStructured.of]]
    * and [[ProgrammingStateSnapScalaModel.of]], which record the meta information the expression's structure implies.
    */
  lazy val javaStructured: ProgrammingStateJavaStructured = source match {
    // A state saved while converted Java still held its library classes reads them as dependencies (see fromRaw).
    case value: ProgrammingStateJavaStructured if value.definedClasses.values.exists(KnownDependencies.isJavaDefinition) =>
      val read = ProgrammingStateJavaStructured.fromRaw(value.toString, value.availableDependencies)
      read.withMetaInformation(value.metaInformation.copy(availableDependencies = read.availableDependencies))
    case value: ProgrammingStateJavaStructured => value
    case _ => ProgrammingStateJavaStructured.of(expression)
  }
  lazy val pythonStructured: ProgrammingStatePythonStructured = source match {
    case value: ProgrammingStatePythonStructured => value
    case _ => ProgrammingStatePythonStructured.of(expression)
  }
  lazy val snapModel: Either[ProgrammingConversionException, ProgrammingStateSnapScalaModel] = source match {
    case value: ProgrammingStateSnapScalaModel => Right(value)
    case _ => scala.util.Try(ProgrammingStateSnapScalaModel.of(expression)).toEither.left.map {
      case conversion: ProgrammingConversionException => conversion
      case other => throw other
    }
  }

  /** This state in `language`, names of the exercise's dictionary spelled in `humanLanguage`: with a dictionary, the
    * program is printed again also in its own language. The result holds what reading a text state to the shared tree
    * applied and reported (when the conversion goes through it), then the writing step of `language` with what that
    * language cannot hold; a failure is the reading's or the writing step's.
    */
  def convertToLanguage(language: ProgrammingLanguage, humanLanguage: HumanLanguage = English): PipelineResult[ProgrammingState] = {
    val throughExpression = language != source.associatedLanguage || environment.names.nonEmpty
    val read = if throughExpression then reading.getOrElse(PipelineResult.Succeeded(())) else PipelineResult.Succeeded(())
    val writing = LanguageWriter.forLanguage(language).map(_.stepInfo).getOrElse(stateInfo)
    read match {
      case failed: PipelineResult.Failed => failed
      case _ => PipelineResult.of(writing, try {
        if language != source.associatedLanguage then requireSharedForm(language)
        val target = if environment.names.isEmpty then inLanguage(language) else spelledIn(language, humanLanguage)
        StepResult.Succeeded(target, if language == source.associatedLanguage then Vector.empty else losses(language))
      } catch { case scala.util.control.NonFatal(error) => StepResult.Failed(PipelineDiagnostic.fromException(error)) })
        .afterWarnings(read.warnings)
    }
  }

  /** The step of a conversion to a language without a writer: the shared tree itself, or a language that has none. */
  private val stateInfo = PipelineStepInfo("be-expression-state", PipelineLayer.BeExpression, "Take the shared tree", "Den gemeinsamen Baum nehmen")

  /** What writing this state's program in another `language` loses: Java's fixed-width integers, and what the
    * language's writer reports ([[LanguageWriter.diagnostics]]).
    */
  private def losses(language: ProgrammingLanguage): Vector[PipelineDiagnostic] =
    Option.when(source.associatedLanguage == Java && declaresIntegers)(PipelineDiagnostic(PipelineMessage(
      "Java integer types stay whole numbers, but their fixed-width overflow is not preserved.",
      "Javas Ganzzahltypen bleiben ganze Zahlen, ihr Überlauf fester Breite bleibt aber nicht erhalten."), kind = PipelineDiagnosticKind.Loss)).toVector ++
      LanguageWriter.forLanguage(language).toVector.flatMap(_.diagnostics(expression))

  /** Whether the Java program declares a variable of a fixed-width integer type (`byte`, `short`, `int`, `long`) in its
    * syntax tree; the counters of `for` loops do not count.
    */
  private def declaresIntegers: Boolean = {
    import it.evadid.vm.conversion.javacode.{JavaFor, JavaType, JavaVariableDeclaration}
    val integral: Set[JavaType] = Set(JavaType.Primitive.Byte, JavaType.Primitive.Short, JavaType.Primitive.Int, JavaType.Primitive.Long)
    val counters = javaSource.syntax.subtree.collect { case loop: JavaFor[?] => loop.init }.flatten.toSet
    javaSource.syntax.subtree.exists {
      case declaration: JavaVariableDeclaration[?] => integral(declaration.javaType) && !counters.exists(_ eq declaration)
      case _ => false
    }
  }

  /** Unfinished or unsupported source keeps its text within its own language, but has no form in
    * another one. The first such part is reported with its kind and, for text sources, its position.
    */
  private def requireSharedForm(target: ProgrammingLanguage): Unit = {
    val text = source match {
      case value: ProgrammingStateJavaStructured => value.toString
      case value: ProgrammingStatePythonStructured => value.toString
      case _ => ""
    }
    def firstLine(fragment: String) = fragment.trim.linesIterator.nextOption().getOrElse("").trim
    expression.expression.subtree.collectFirst {
      case value @ BeExpressionUnparsable(fragment, reason, Some(origin)) if origin != target =>
        (value, ProgrammingConversionKind.Unparsable, s"$reason: ${firstLine(fragment)}")
      case value @ BeExpressionUnsupported(fragment, Some(origin), reason, _) if origin != target =>
        (value, ProgrammingConversionKind.UnsupportedConstruct,
          if reason.nonEmpty then s"$reason: ${firstLine(fragment)}" else s"${firstLine(fragment)} has no form in $target.")
    }.foreach { (value, kind, message) =>
      val identity = it.evadid.vm.parsing.source.SourceIdentity[it.evadid.vm.code.abstractions.BeExpression](value)
      val span = reading.flatMap(_.toOption).flatMap(_.sourceOrigins.get(identity))
      val lines = it.evadid.vm.parsing.source.SourceLines(text)
      throw new ProgrammingConversionException(message, it.evadid.vm.code.errors.ProgrammingConversionError(kind,
        span.map(_.startLine), span.map(value => lines.column(value.start)), span))
    }
  }

  /** Converter 3 with names spelled in `humanLanguage`; BeExpression states keep their names' every spelling. */
  private def spelledIn(language: ProgrammingLanguage, humanLanguage: HumanLanguage): ProgrammingState = language match {
    case Python => ProgrammingStatePythonStructured.of(expression, humanLanguage)
    case Java => ProgrammingStateJavaStructured.of(expression, humanLanguage)
    case SnapLanguage => ProgrammingStateSnapScalaModel.of(expression, humanLanguage)
    case other => inLanguage(other)
  }

  private def inLanguage(language: ProgrammingLanguage): ProgrammingState = language match {
    case Python => pythonStructured
    case Java => javaStructured
    case SnapLanguage => snapModel.fold(failure => throw failure, _.persistent)
    case EvaLanguage => expression
    case _ => throw UnsupportedOperationException(s"Programming language '$language' cannot be converted.")
  }
}
