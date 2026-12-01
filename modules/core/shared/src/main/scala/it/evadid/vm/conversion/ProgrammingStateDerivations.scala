package it.evadid.vm.conversion

import it.evadid.vm.conversion.pythonexpression.PythonToExpression
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported, ProgrammingConversionException, ProgrammingConversionKind}
import it.evadid.vm.conversion.expressionjava.ExpressionToJava
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.expressionpython.ExpressionToPython
import it.evadid.vm.conversion.expressionsnap.ExpressionToSnap
import it.evadid.vm.conversion.printing.ModuleLayout
import it.evadid.vm.conversion.structured.PreparedProgramSource
import it.evadid.vm.parsing.source.{JavaSource, PythonSource, SourceParsing, SyntaxFailure}
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.conversion.snapexpression.SnapToExpression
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

  /** How a Java state reads its entry class ([[JavaStateMetaInformation]]); other states print module code. */
  private def mainIsModule: Boolean = source match {
    case value: ProgrammingStateJavaStructured => value.metaInformation.mainIsModule
    case _ => true
  }

  /** The Java text of this state, read by the parsing pipeline ([[SourceParsing]]). */
  lazy val javaSource: JavaSource = SourceParsing.parse(javaCode, SourceLanguage.Java)

  /** The Python text this state converts from: classes hoisted before module code. */
  lazy val pythonSource: PythonSource = SourceParsing.parse(preparedSource.code, SourceLanguage.Python)

  /** Converter 2, state to BeExpression: each language's one parser. The expression keeps the state's dependencies. */
  lazy val expression: ProgrammingStateBeExpression = withoutOwnLibraryClasses(source match {
    case value: ProgrammingStateBeExpression => value
    case _: ProgrammingStateJavaStructured =>
      ProgrammingStateBeExpression.of(javaSource.parsed(environment, mainIsModule).fold(error => throw error, _.expression.expression), source.availableDependencies)
    case _: ProgrammingStatePythonStructured =>
      ProgrammingStateBeExpression.of(pythonProgram._1.fullProgram, source.availableDependencies)
    case value: ProgrammingStateSnapScalaModel =>
      ProgrammingStateBeExpression.of(SnapToExpression.convert(value.model, value.metaInformation).expression, value.availableDependencies)
  })

  /** Python's program and the definitions it bound. Package-private members, which Python cannot show, come from the
    * meta information.
    */
  private lazy val pythonProgram: (it.evadid.vm.BeProgram, PythonToExpression.Details) = source match {
    case value: ProgrammingStatePythonStructured if value.metaInformation.visibilities.nonEmpty =>
      PythonToExpression.convert(pythonSource.neutral.withVisibility(Function.unlift((owner, member) => {
        val ownerName = it.evadid.vm.naming.BeEntityName.fromCodeString(owner)
        value.metaInformation.visibilities.get(member.fold(it.evadid.vm.editing.BeProgramStructure.classKey(ownerName))(name =>
          it.evadid.vm.editing.BeProgramStructure.memberKey(ownerName, it.evadid.vm.naming.BeEntityName.fromCodeString(name))))
      })), environment)
    case _ =>
      val parsed = pythonSource.parsed(environment)
      parsed.program -> parsed.details
  }

  /** Java's declared functions (step 1) with the definition [[expression]] holds for each, by which editors locate the
    * source of a definition; none while the program cannot be read.
    */
  lazy val javaFunctions: Vector[it.evadid.vm.parsing.source.JavaFunctionParsed] =
    javaSource.parsed(environment, mainIsModule).toOption.toVector.flatMap(_.functions)

  /** Python's declared functions (step 1) with the definition [[expression]] holds for each. */
  lazy val pythonFunctions: Vector[it.evadid.vm.parsing.source.PythonFunctionParsed] = pythonSource.functions(pythonProgram._2)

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
  /** Python source text: a Python state's own text, otherwise printed from [[expression]]. */
  lazy val pythonCode: String = source match {
    case value: ProgrammingStatePythonStructured => value.toString
    case _ => ExpressionToPython.convert(expression.expression)
  }
  /** Java source text: a Java state's own text, otherwise printed from [[expression]]. */
  lazy val javaCode: String = source match {
    case value: ProgrammingStateJavaStructured => value.toString
    case _ => ExpressionToJava.convert(expression.expression)
  }
  /** Snap project XML: a Snap state's own project, otherwise generated from [[expression]]. */
  lazy val snapXml: String = source match {
    case value: ProgrammingStateSnapScalaModel => value.projectXml
    case _ => ExpressionToSnap.convert(expression.expression)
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
    case _ =>
      requireSharedForm(Java)
      ProgrammingStateJavaStructured.of(expression)
  }
  lazy val pythonStructured: ProgrammingStatePythonStructured = source match {
    case value: ProgrammingStatePythonStructured => value
    case _ =>
      requireSharedForm(Python)
      ProgrammingStatePythonStructured.of(expression)
  }
  lazy val snapModel: Either[ProgrammingConversionException, ProgrammingStateSnapScalaModel] = source match {
    case value: ProgrammingStateSnapScalaModel => Right(value)
    case _ => scala.util.Try(ProgrammingStateSnapScalaModel.of(expression)).toEither.left.map {
      case conversion: ProgrammingConversionException => conversion
      case other => throw other
    }
  }

  def convertToLanguage(language: ProgrammingLanguage): ConversionResult = {
    try {
      if language != source.associatedLanguage then requireSharedForm(language)
      val target = inLanguage(language)
      // Integer declarations in the program itself; library classes, casts and repeat counters do not count.
      // Scala.js regular expressions support neither look-behind nor \p{L}: the optional group marks
      // repeat counters, and the letter range is explicit.
      val integerDeclaration = "(for\\s*\\(\\s*)?\\b(?:byte|short|int|long)\\s+[A-Za-z_$\\u00C0-\\uFFFF]".r
      val numericWarnings = Option.when(source.associatedLanguage == Java && language != Java &&
          integerDeclaration.findAllMatchIn(javaSource.structured.codeMasked).exists(_.group(1) == null)) {
        // A note, not a loss: whole numbers stay whole in every language; only Java's overflow past 2^31 differs.
        ConversionInfo("Java integer types stay whole numbers, but their fixed-width overflow is not preserved.",
          it.evadid.util.logging.LoggingLevel.WARN, false)
      }.toSeq
      val droppedComments = Option.when(language == SnapLanguage && source.associatedLanguage != SnapLanguage &&
          expression.expression.subtree.exists(_.isInstanceOf[it.evadid.vm.code.errors.BeSingleLineComment])) {
        ConversionInfo("Snap scripts have no comment statements; comments were not converted.", it.evadid.util.logging.LoggingLevel.INFO, false)
      }.toSeq
      ConversionResult(source, Some(target), preparedSource.diagnostics ++ numericWarnings ++ droppedComments)
    }
    catch { case scala.util.control.NonFatal(error) => ConversionResult.failed(source, error) }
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
      case value @ BeExpressionUnparsable(fragment, reason, Some(origin), _) if origin != target =>
        (value, ProgrammingConversionKind.Unparsable, s"$reason: ${firstLine(fragment)}")
      case value @ BeExpressionUnsupported(fragment, Some(origin), reason, _) if origin != target =>
        (value, ProgrammingConversionKind.UnsupportedConstruct,
          if reason.nonEmpty then s"$reason: ${firstLine(fragment)}" else s"${firstLine(fragment)} has no form in $target.")
    }.foreach { (value, kind, message) =>
      val identity = it.evadid.vm.parsing.source.SourceIdentity[it.evadid.vm.code.abstractions.BeExpression](value)
      val span = source.associatedLanguage match {
        case Java => javaSource.parsed(environment, mainIsModule).toOption.flatMap(_.sourceOrigins.get(identity))
        case Python => pythonSource.parsed(environment).details.sourceOrigins.get(identity).flatMap { prepared =>
          preparedSource.origins.flatMap(_.originalSpan(prepared, text))
        }
        case _ => None
      }
      val lines = it.evadid.vm.parsing.source.SourceLines(text)
      throw new ProgrammingConversionException(message, it.evadid.vm.code.errors.ProgrammingConversionError(kind,
        span.map(_.startLine), span.map(value => lines.column(value.start)), span))
    }
  }

  private def inLanguage(language: ProgrammingLanguage): ProgrammingState = language match {
    case Python => pythonStructured
    case Java => javaStructured
    case SnapLanguage => snapModel.fold(failure => throw failure, _.persistent)
    case EvaLanguage => expression
    case _ => throw UnsupportedOperationException(s"Programming language '$language' cannot be converted.")
  }
}
