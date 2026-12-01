package it.evadid.vm.pipeline

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.BeProgram
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.javaexpression.JavaToExpression
import it.evadid.vm.conversion.parsed.ParsedProgramBuilder
import it.evadid.vm.conversion.pythonexpression.PythonToExpression
import it.evadid.vm.pipeline.ast.{GenericAstElement, Program, ProgramPart}
import it.evadid.vm.pipeline.intrinsics.ReadIntrinsicCalls
import it.evadid.vm.pipeline.javacode.{JavaCompilationUnit, JavaProgramParser, JavaToNeutral, MoveMainMethodsToGlobalCode}
import it.evadid.vm.pipeline.names.UnifyNames
import it.evadid.vm.pipeline.neutral.{NeutralPatterns, NeutralProgram}
import it.evadid.vm.pipeline.patterns.SameTypePattern
import it.evadid.vm.pipeline.pythoncode.{PythonLibraryCode, PythonModule, PythonProgramParser, PythonToNeutral}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression

/** Module 7: the reading routes as compositions of the modules' steps. Each atomic step has one implementation; a
  * route is only their composition, e.g. raw Java to the shared tree:
  *
  * {{{
  * javaSyntax andThen javaGlobalCode andThen javaLowering andThen neutralReading(Java, environment) andThen javaBinding(environment)
  * }}}
  *
  * The text-keyed steps are cached ([[JavaProgramParser.parseModuleStep]]); [[it.evadid.vm.parsing.source.SourceParsing]]
  * keeps each source's results.
  */
object ControllerPipelines {
  /** A Java program's text and its trees (one module: the whole text). */
  final case class JavaRead(source: String, program: Program[JavaCompilationUnit])

  private def step[I, O](id: String, english: String, german: String)(function: I => O): SyncPipeline[I, O] =
    Pipeline.syncFromFunction(PipelineStepInfo(id, english, german))(input => StepResult.Succeeded(function(input)))

  /** A pattern as a step: the tree with the pattern applied. */
  def pattern[T <: GenericAstElement](replacement: SameTypePattern[T]): SyncPipeline[T, T] =
    Pipeline.syncFromFunction(PipelineStepInfo(PipelineStepId(replacement.id), replacement.patternDescription))(tree =>
      StepResult.Succeeded(replacement.applyTo(tree)._1))

  /** Modules 1–2: a Java text read into its syntax tree; unreadable statements stay as nodes. */
  val javaSyntax: SyncPipeline[String, JavaRead] = step("java-syntax", "Read Java", "Java lesen") { text =>
    JavaRead(text, Program(AppLanguage.Java, classDefinitions = Vector(JavaProgramParser.parseModuleStep((ProgramPart.ClassDefinition, text))
      .toOption.getOrElse(throw IllegalStateException("Reading Java failed.")))))
  }

  /** Module 4: classes' starts and static members become global code. */
  val javaGlobalCode: SyncPipeline[JavaRead, JavaRead] = step("java-global-code", "Move main methods to global code",
    "main-Methoden in globalen Code verschieben")(read => read.copy(program = MoveMainMethodsToGlobalCode(Vector(read.source)).applyTo(read.program)._1))

  /** Java's lowering to the neutral layer. */
  val javaLowering: SyncPipeline[JavaRead, NeutralProgram] = step("java-lowering", "Translate Java to the shared form",
    "Java in die gemeinsame Form übersetzen")(read => JavaToNeutral(read.source, read.program))

  val javaToNeutral: SyncPipeline[String, NeutralProgram] = javaSyntax.andThen(javaGlobalCode).andThen(javaLowering)

  /** A Python program's text as read (verbatim library definitions blanked, [[PythonLibraryCode]]), its tree (one
    * module of global code) and the module-level functions among the blanked library definitions.
    */
  final case class PythonRead(source: String, program: Program[PythonModule], libraryFunctions: Set[String])

  /** Modules 1–2: a Python text read into its syntax tree; unreadable lines stay as nodes. */
  val pythonSyntax: SyncPipeline[String, PythonRead] = step("python-syntax", "Read Python", "Python lesen") { text =>
    val masked = PythonLibraryCode.masked(text)
    PythonRead(masked, Program(AppLanguage.Python, globalCode = Vector(PythonProgramParser.parseModuleStep((ProgramPart.GlobalCode, masked))
      .toOption.getOrElse(throw IllegalStateException("Reading Python failed.")))), PythonLibraryCode.functions(text))
  }

  /** Python's lowering to the neutral layer. */
  val pythonLowering: SyncPipeline[PythonRead, NeutralProgram] = step("python-lowering", "Translate Python to the shared form",
    "Python in die gemeinsame Form übersetzen")(read => PythonToNeutral(read.source, read.program, read.libraryFunctions))

  val pythonToNeutral: SyncPipeline[String, NeutralProgram] = pythonSyntax.andThen(pythonLowering)

  /** Modules 4–6 on the neutral layer: the language's built-in spellings, the exercise's names, the shared patterns. */
  def neutralReading(language: ProgrammingLanguage, environment: ProgrammingEnvironment): SyncPipeline[NeutralProgram, NeutralProgram] =
    (Seq(pattern(ReadIntrinsicCalls(language)), pattern(UnifyNames(environment))) ++ NeutralPatterns.all.map(pattern)).reduce(_.andThen(_))

  /** Binding to the shared tree, with what the binder recorded about the source. */
  def javaBinding(environment: ProgrammingEnvironment): SyncPipeline[NeutralProgram, (ProgrammingStateBeExpression, ParsedProgramBuilder.Result)] =
    step("java-binding", "Bind Java to the shared tree", "Java an den gemeinsamen Baum binden")(JavaToExpression.convert(_, environment))

  def pythonBinding(environment: ProgrammingEnvironment): SyncPipeline[NeutralProgram, (BeProgram, PythonToExpression.Details)] =
    step("python-binding", "Bind Python to the shared tree", "Python an den gemeinsamen Baum binden")(PythonToExpression.convert(_, environment))

  /** The reading routes from the neutral layer to the shared tree. */
  def javaFromNeutral(environment: ProgrammingEnvironment): SyncPipeline[NeutralProgram, (ProgrammingStateBeExpression, ParsedProgramBuilder.Result)] =
    neutralReading(AppLanguage.Java, environment).andThen(javaBinding(environment))

  def pythonFromNeutral(environment: ProgrammingEnvironment): SyncPipeline[NeutralProgram, (BeProgram, PythonToExpression.Details)] =
    neutralReading(AppLanguage.Python, environment).andThen(pythonBinding(environment))

  /** A result as converters report it: the output, or the failure as a conversion error. */
  def outcome[O](result: PipelineResult[O]): Either[it.evadid.vm.code.errors.ProgrammingConversionException, O] = result match {
    case PipelineResult.Succeeded(output, _) => Right(output)
    case PipelineResult.Failed(_, error, _) => Left(error.toConversionException)
  }
}
