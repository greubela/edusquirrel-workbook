package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, ProgrammingConversionException, ProgrammingConversionKind}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.printing.ModuleLayout
import it.evadid.vm.conversion.structured.PreparedProgramSource
import it.evadid.vm.parsing.source.{JavaSource, PythonSource, SourceParsing, SyntaxFailure}
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.conversion.layer.PipelineResult
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ModuleId, ModuleMeta, RawModule, RawProgram, SourceKind}
import it.evadid.vm.conversion.snapmodelxml.SnapModelToXml.*
import it.evadid.workbook.interactions.programming.state.*

/** Owned by one immutable state and the environment it is read in. Views and graders share its parsing and
  * projections. Library calls bind only to the libraries `environment` provides ([[dependencies.ProgrammingEnvironment]]).
  */
final class ProgrammingStateDerivations private[evadid](source: ProgrammingState, environment: dependencies.ProgrammingEnvironment) {
  private lazy val preparedSource = source match {
    case value: ProgrammingStateJavaStructured => PreparedProgramSource(value.toString, Java)
    case value: ProgrammingStatePythonStructured => PreparedProgramSource(value.toString, Python)
    case _ => PreparedProgramSource("", Seq.empty)
  }

  /** The Java text of this state, read by the parsing pipeline ([[SourceParsing]]). */
  lazy val javaSource: JavaSource = SourceParsing.parse(javaCode, SourceLanguage.Java)

  /** The Python text this state converts from: classes hoisted before module code. */
  lazy val pythonSource: PythonSource = SourceParsing.parse(preparedSource.code, SourceLanguage.Python)

  /** A text state as Layer 0, read through [[ProgrammingStateConverter.read]]: Java's text as one compilation unit,
    * Python's text with its classes hoisted before module code ([[preparedSource]]), the visibilities Python cannot
    * show as the module's meta information. None for other states.
    */
  private lazy val raw: Option[RawProgram] = {
    def single(kind: SourceKind, text: String, meta: ModuleMeta) =
      RawProgram(Vector(RawModule(ModuleId.forKind(kind), ModuleFormat(kind, ModuleEncoding.Source), text, meta)), source.availableDependencies)
    source match {
      case _: ProgrammingStateJavaStructured => Some(single(SourceKind.JavaCompilationUnit, javaCode, ModuleMeta.empty))
      case value: ProgrammingStatePythonStructured =>
        Some(single(SourceKind.PythonModule, preparedSource.code, ModuleMeta(visibilities = value.metaInformation.visibilities)))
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
    case _: ProgrammingStateJavaStructured => reading.flatMap(_.toOption).toVector.flatMap(_.appliedPatterns)
    case value: ProgrammingStatePythonStructured => reading.flatMap(_.toOption).toVector
      .flatMap(_.appliedPatterns).flatMap(applied => preparedSource.origins.flatMap(_.originalSpan(applied.span, value.toString))
        .map(span => applied.copy(location = applied.location.copy(span = span))))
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
    * program is printed again also in its own language.
    */
  def convertToLanguage(language: ProgrammingLanguage, humanLanguage: HumanLanguage = English): ConversionResult = {
    try {
      if language != source.associatedLanguage then requireSharedForm(language)
      val target = if environment.names.isEmpty then inLanguage(language) else spelledIn(language, humanLanguage)
      val numericWarnings = Option.when(source.associatedLanguage == Java && language != Java && declaresIntegers) {
        ConversionInfo("Java integer types stay whole numbers, but their fixed-width overflow is not preserved.",
          it.evadid.util.logging.LoggingLevel.WARN, true)
      }.toSeq
      val droppedComments = Option.when(language == SnapLanguage && source.associatedLanguage != SnapLanguage &&
          expression.expression.subtree.exists(_.isInstanceOf[it.evadid.vm.code.errors.BeSingleLineComment])) {
        ConversionInfo("Snap scripts have no comment statements; comments were not converted.", it.evadid.util.logging.LoggingLevel.INFO, false)
      }.toSeq
      ConversionResult(source, Some(target), preparedSource.diagnostics ++ numericWarnings ++ droppedComments)
    }
    catch { case scala.util.control.NonFatal(error) => ConversionResult.failed(source, error) }
  }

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
      val origin = reading.flatMap(_.toOption).flatMap(_.sourceOrigins.get(identity))
      val span = source.associatedLanguage match {
        case Java => origin
        case Python => origin.flatMap(prepared => preparedSource.origins.flatMap(_.originalSpan(prepared, text)))
        case _ => None
      }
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
