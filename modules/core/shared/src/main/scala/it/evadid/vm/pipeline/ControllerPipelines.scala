package it.evadid.vm.pipeline

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.vm.BeProgram
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.javaexpression.JavaToExpression
import it.evadid.vm.conversion.parsed.ParsedProgramBuilder
import it.evadid.vm.conversion.pythonexpression.PythonToExpression
import it.evadid.vm.pipeline.ast.{GenericAstElement, NormalizedTree, Program, ProgramPart, RawProgram}
import it.evadid.vm.pipeline.intrinsics.ReadIntrinsicCalls
import it.evadid.vm.pipeline.javacode.{BeToJava, ExpandCompoundAssignments, ExpandIncrements, JavaCompilationUnit, JavaProgramParser, JavaToNeutral, MoveMainMethodsToGlobalCode, TextComparisonsToOperators}
import it.evadid.vm.parsing.source.SourceSpan
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.pipeline.names.UnifyNames
import it.evadid.vm.pipeline.neutral.{NeutralPatterns, NeutralProgram}
import it.evadid.vm.pipeline.patterns.SameTypePattern
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.snapexpression.SnapExpressionSupport
import it.evadid.vm.conversion.turtlestitchexpression.{TurtleStitchModelMapper, TurtleStitchProgramModel}
import it.evadid.vm.pipeline.snapcode.{BeToSnap, SnapToNeutral}
import it.evadid.vm.pipeline.uml.UmlClasses
import it.evadid.workbook.interactions.programming.state.{ProgrammingStateBeExpression, SnapStateMetaInformation}
import it.evadid.workbook.interactions.programming.state.snap.{SnapCanvasLayout, SnapScalaModel}
import it.evadid.vm.pipeline.pythoncode.{BeToPython, PythonLibraryCode, PythonModule, PythonProgramParser, PythonSourcePatterns, PythonToNeutral}

/** Module 7: the reading routes as compositions of the modules' steps. Each atomic step has one implementation; a
  * route is only their composition, e.g. raw Java to the shared tree:
  *
  * {{{
  * javaSyntax andThen javaGlobalCode andThen javaPatterns andThen javaLowering andThen neutralReading(Java, environment) andThen javaBinding(environment)
  * }}}
  *
  * Snap reads alike: `snapProject andThen snapLowering andThen snapFromNeutral(environment)` ([[snapReading]]).
  *
  * The text-keyed steps are cached ([[JavaProgramParser.parseModuleStep]]); [[it.evadid.vm.parsing.source.SourceParsing]]
  * keeps each source's results.
  */
object ControllerPipelines {
  /** A Java program's text and its trees (one module: the whole text). */
  final case class JavaRead(source: String, program: Program[JavaCompilationUnit])

  private def step[I, O](id: String, english: String, german: String)(function: I => O): SyncPipeline[I, O] =
    Pipeline.syncFromFunction(PipelineStepInfo(id, english, german))(input => StepResult.Succeeded(function(input)))

  /** One application of a pattern while reading: the pattern, its description, and where the element it replaced stands
    * in the read text. The reading routes report them as their pattern steps' diagnostics ([[appliedPatterns]]).
    */
  final case class AppliedPattern(patternId: String, description: LanguageMap[HumanLanguage], span: SourceSpan)

  /** The module of a pattern step's diagnostics: the text the route read. */
  private val readText = "read-text"

  /** `tree` with `replacement` applied, reporting the elements it replaced. */
  private def applied[T <: GenericAstElement](replacement: SameTypePattern[T], tree: T): StepResult[T] = {
    val (after, info) = replacement.applyTo(tree)
    StepResult.Succeeded(after, info.toVector.flatMap(_ => replacement.replacedSpans(tree)).map(span =>
      PipelineDiagnostic(replacement.patternDescription, Some(PipelineLocation(readText, span)))))
  }

  /** A pattern as a step on the part `tree` of its input `R`. */
  private def patternOn[R, T <: GenericAstElement](replacement: SameTypePattern[T])(tree: R => T, updated: (R, T) => R): SyncPipeline[R, R] =
    Pipeline.syncFromFunction(PipelineStepInfo(PipelineStepId(replacement.id), replacement.patternDescription))((input: R) =>
      applied(replacement, tree(input)) match {
        case StepResult.Succeeded(after, replaced) => StepResult.Succeeded(updated(input, after), replaced)
        case failed: StepResult.Failed => failed
      })

  /** A pattern as a step: the tree with the pattern applied. */
  def pattern[T <: GenericAstElement](replacement: SameTypePattern[T]): SyncPipeline[T, T] =
    patternOn[T, T](replacement)(identity, (_, after) => after)

  /** The patterns a reading applied, in order, from its steps' diagnostics. */
  def appliedPatterns(warnings: Seq[StepDiagnostics]): Vector[AppliedPattern] =
    warnings.toVector.flatMap(step => step.diagnostics.collect {
      case PipelineDiagnostic(description, Some(PipelineLocation(`readText`, span)), _, _) => AppliedPattern(step.step.value, description, span)
    })

  /** A text and its tokens ([[it.evadid.vm.parsing.source.SourceTokens]]). */
  final case class TokensRead(source: String, tokens: Seq[it.evadid.vm.parsing.source.SourceTokens.Token])

  /** Java's tokens; the structure step and the calls a text makes ([[it.evadid.vm.parsing.source.SourceCalls]]) read them.
    * Cached by the text.
    */
  val javaTokens: SyncPipeline[String, TokensRead] =
    step("java-tokens", "Read the Java tokens", "Java-Tokens lesen")((text: String) =>
      TokensRead(text, it.evadid.vm.parsing.source.SourceTokens.lex(text, python = false))).cachedBy(identity, Some(32))

  /** Python's tokens, cached by the text. */
  val pythonTokens: SyncPipeline[String, TokensRead] =
    step("python-tokens", "Read the Python tokens", "Python-Tokens lesen")((text: String) =>
      TokensRead(text, it.evadid.vm.parsing.source.SourceTokens.lex(text, python = true))).cachedBy(identity, Some(32))

  /** Step 1 for Java: tolerant declarations (classes, members, bracket balance) of text that may be unfinished, which
    * editors and the class hoisting of raw text read ([[it.evadid.vm.parsing.source.JavaSourceStructured]]).
    */
  val javaStructure: SyncPipeline[String, it.evadid.vm.parsing.source.JavaSourceStructured] = javaTokens.andThen(
    step("java-structure", "Find the Java declarations", "Java-Deklarationen finden")((read: TokensRead) =>
      it.evadid.vm.parsing.source.JavaStructureStep(read.source, read.tokens)))

  /** Step 1 for Python: tolerant lines and declarations ([[it.evadid.vm.parsing.source.PythonSourceStructured]]). */
  val pythonStructure: SyncPipeline[String, it.evadid.vm.parsing.source.PythonSourceStructured] = pythonTokens.andThen(
    step("python-structure", "Find the Python declarations", "Python-Deklarationen finden")((read: TokensRead) =>
      it.evadid.vm.parsing.source.PythonStructureStep(read.source, read.tokens)))

  /** Step 1 for Snap: the XML text's lexical structure ([[it.evadid.vm.parsing.source.SnapSourceStructured]]). */
  val snapStructure: SyncPipeline[String, it.evadid.vm.parsing.source.SnapSourceStructured] =
    step("snap-structure", "Find the Snap XML structure", "Snap-XML-Struktur finden")(it.evadid.vm.parsing.source.SnapSourceStructured.lex)

  /** Step 2 for Snap: the document's XML nodes, or where the XML is broken. */
  val snapDocument: SyncPipeline[it.evadid.vm.parsing.source.SnapSourceStructured,
      Either[it.evadid.vm.parsing.source.SyntaxFailure, Vector[SnapScalaModel.Node]]] =
    step("snap-document", "Read the Snap XML", "Snap-XML lesen")(it.evadid.vm.parsing.source.SnapDocumentStep(_))

  /** Modules 1–2: a Java text read into its syntax tree; unreadable statements stay as nodes. */
  val javaSyntax: SyncPipeline[String, JavaRead] = step("java-syntax", "Read Java", "Java lesen") { text =>
    JavaRead(text, Program(AppLanguage.Java, classDefinitions = Vector(JavaProgramParser.parseModuleStep((ProgramPart.ClassDefinition, text))
      .toOption.getOrElse(throw IllegalStateException("Reading Java failed.")))))
  }

  /** A Java text's classes as a UML diagram, read as written ([[UmlClasses]]). */
  val javaUml: SyncPipeline[String, UmlClasses.UmlRead] = javaSyntax.andThen(UmlClasses.java)

  /** Module 4: classes' starts and static members become global code. */
  val javaGlobalCode: SyncPipeline[JavaRead, JavaRead] = Pipeline.syncFromFunction(PipelineStepInfo("java-move-main-methods-to-global-code",
    "Move main methods to global code", "main-Methoden in globalen Code verschieben"))((read: JavaRead) =>
    applied(MoveMainMethodsToGlobalCode(Vector(read.source)), read.program) match {
      case StepResult.Succeeded(program, replaced) => StepResult.Succeeded(read.copy(program = program), replaced)
      case failed: StepResult.Failed => failed
    })

  /** Module 4: Java's own forms that have a shared meaning become it (compound assignments, increments, text
    * comparisons).
    */
  val javaPatterns: SyncPipeline[JavaRead, JavaRead] =
    Seq(ExpandCompoundAssignments, ExpandIncrements, TextComparisonsToOperators).map(onJavaProgram).reduce(_.andThen(_))

  /** A pattern on a Java program as a step. */
  private def onJavaProgram(replacement: SameTypePattern[Program[JavaCompilationUnit]]): SyncPipeline[JavaRead, JavaRead] =
    patternOn[JavaRead, Program[JavaCompilationUnit]](replacement)(_.program, (read, program) => read.copy(program = program))

  /** Java's lowering to the neutral layer. */
  val javaLowering: SyncPipeline[JavaRead, NeutralProgram] = step("java-lowering", "Translate Java to the shared form",
    "Java in die gemeinsame Form übersetzen")(read => JavaToNeutral(read.source, read.program))

  /** A Java text as its normalized program: read up to the language patterns, positions erased. Two texts are the same
    * normalized program when these are equal; round trips compare them.
    */
  val javaNormalized: SyncPipeline[String, NormalizedTree] = javaSyntax.andThen(javaGlobalCode).andThen(javaPatterns)
    .andThen(step("java-normalized", "Normalize Java", "Java normalisieren")((read: JavaRead) => NormalizedTree.of(read.program, read.source)))

  val javaToNeutral: SyncPipeline[String, NeutralProgram] = javaSyntax.andThen(javaGlobalCode).andThen(javaPatterns).andThen(javaLowering)

  /** A Python program's text as read (verbatim library definitions blanked, [[PythonLibraryCode]]) and its tree (one
    * module of global code).
    */
  final case class PythonRead(source: String, program: Program[PythonModule])

  /** Modules 1–2: a Python text read into its syntax tree; unreadable lines stay as nodes. */
  val pythonSyntax: SyncPipeline[String, PythonRead] = step("python-syntax", "Read Python", "Python lesen") { text =>
    val masked = PythonLibraryCode.masked(text)
    PythonRead(masked, Program(AppLanguage.Python, globalCode = Vector(PythonProgramParser.parseModuleStep((ProgramPart.GlobalCode, masked))
      .toOption.getOrElse(throw IllegalStateException("Reading Python failed.")))))
  }

  /** Module 4: Python's own forms that have a shared meaning become it ([[PythonSourcePatterns]]). */
  val pythonPatterns: SyncPipeline[PythonRead, PythonRead] = PythonSourcePatterns.all.map(replacement =>
    patternOn[PythonRead, Program[PythonModule]](replacement)(_.program, (read, program) => read.copy(program = program))).reduce(_.andThen(_))

  /** Python's lowering to the neutral layer. */
  val pythonLowering: SyncPipeline[PythonRead, NeutralProgram] = step("python-lowering", "Translate Python to the shared form",
    "Python in die gemeinsame Form übersetzen")(read => PythonToNeutral(read.source, read.program))

  /** A Python text as its normalized program: read up to the language patterns, positions erased ([[javaNormalized]]). */
  val pythonNormalized: SyncPipeline[String, NormalizedTree] = pythonSyntax.andThen(pythonPatterns)
    .andThen(step("python-normalized", "Normalize Python", "Python normalisieren")((read: PythonRead) => NormalizedTree.of(read.program, read.source)))

  /** A Python text's classes and module code as a UML diagram, read as written ([[UmlClasses]]). */
  val pythonUml: SyncPipeline[String, UmlClasses.UmlRead] = pythonSyntax.andThen(UmlClasses.python)

  val pythonToNeutral: SyncPipeline[String, NeutralProgram] = pythonSyntax.andThen(pythonPatterns).andThen(pythonLowering)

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

  /** A Snap program read into the shared tree, with the canvas layout of its scripts. */
  final case class SnapRead(expression: BeStartProgram, canvasLayout: SnapCanvasLayout)

  /** A Snap document read as its project with `meta` information; blocks without a shared form fail. */
  val snapProject: SyncPipeline[(SnapScalaModel.Document, SnapStateMetaInformation), TurtleStitchProgramModel.Project] =
    step("snap-project", "Read the Snap project", "Snap-Projekt lesen") { (document, meta) =>
      val project = TurtleStitchModelMapper.toProject(document).copy(meta = meta)
      val unsupported = SnapExpressionSupport.unsupportedSnapSelectors(document, project)
      if unsupported.nonEmpty then
        throw it.evadid.vm.code.errors.ProgrammingConversionException.unsupported(s"Unsupported Snap blocks: ${unsupported.mkString(", ")}")
      project
    }

  /** Snap's lowering to the neutral layer. */
  val snapLowering: SyncPipeline[TurtleStitchProgramModel.Project, SnapToNeutral.Lowered] =
    step("snap-lowering", "Translate Snap to the shared form", "Snap in die gemeinsame Form übersetzen")(SnapToNeutral(_))

  /** The neutral reading patterns on a Snap program, keeping its canvas layout. */
  private def snapNeutralReading(environment: ProgrammingEnvironment): SyncPipeline[SnapToNeutral.Lowered, SnapToNeutral.Lowered] = {
    val reading = neutralReading(AppLanguage.SnapLanguage, environment)
    new SyncPipeline[SnapToNeutral.Lowered, SnapToNeutral.Lowered] {
      override val steps: Vector[PipelineStepInfo] = reading.steps
      override def apply(input: SnapToNeutral.Lowered): PipelineResult[SnapToNeutral.Lowered] =
        Pipeline.continue(reading(input.program))(program => PipelineResult.Succeeded(input.copy(program = program)))
    }
  }

  def snapBinding(environment: ProgrammingEnvironment): SyncPipeline[SnapToNeutral.Lowered, SnapRead] =
    step("snap-binding", "Bind Snap to the shared tree", "Snap an den gemeinsamen Baum binden") { lowered =>
      SnapRead(BeStartProgram(ParsedProgramBuilder(AppLanguage.SnapLanguage, environment).build(lowered.program).expression), lowered.canvasLayout)
    }

  def snapFromNeutral(environment: ProgrammingEnvironment): SyncPipeline[SnapToNeutral.Lowered, SnapRead] =
    snapNeutralReading(environment).andThen(snapBinding(environment))

  /** A Snap document with meta information to the shared tree. */
  def snapReading(environment: ProgrammingEnvironment): SyncPipeline[(SnapScalaModel.Document, SnapStateMetaInformation), SnapRead] =
    snapProject.andThen(snapLowering).andThen(snapFromNeutral(environment))

  /** A program as a writer writes it: its classes by name, then its global code (Python's main script). */
  final case class WrittenProgram(language: ProgrammingLanguage, classes: scala.collection.immutable.VectorMap[it.evadid.vm.naming.BeEntityName, String],
      globalCode: Vector[String] = Vector.empty) {
    def rawProgram: RawProgram = RawProgram(language, classes.values.toVector, globalCode)
  }

  /** The program as Java in its normalized form, one module per class, names spelled in `humanLanguage` ([[BeToJava]]). */
  def javaWriting(humanLanguage: HumanLanguage): SyncPipeline[ProgrammingStateBeExpression, WrittenProgram] =
    step("be-to-java", "Write Java", "Java schreiben")(program => WrittenProgram(AppLanguage.Java, BeToJava.classes(program.expression, humanLanguage)))

  /** One statement or value as Java ([[BeToJava.fragment]]). */
  def javaFragment(humanLanguage: HumanLanguage): SyncPipeline[it.evadid.vm.code.abstractions.BeExpression, String] =
    step("be-to-java-fragment", "Write Java", "Java schreiben")(BeToJava.fragment(_, humanLanguage))

  /** The program as Python in its normalized form: its classes, then the rest of the module with startup in `def main()`
    * ([[BeToPython.program]]), names spelled in `humanLanguage`.
    */
  def pythonWriting(humanLanguage: HumanLanguage): SyncPipeline[ProgrammingStateBeExpression, WrittenProgram] =
    step("be-to-python", "Write Python", "Python schreiben") { program =>
      val (classes, script) = BeToPython.program(program.expression, humanLanguage)
      WrittenProgram(AppLanguage.Python, classes, Vector(script))
    }

  /** A program as one Python module as execution runs it, startup as it is ([[BeToPython.script]]). */
  val pythonForExecution: SyncPipeline[it.evadid.vm.code.abstractions.BeExpression, String] =
    step("be-to-python-script", "Write Python to run", "Python zum Ausführen schreiben")(BeToPython.script(_, it.evadid.core.datastructures.language.AppLanguage.English))

  /** One statement or value as Python ([[BeToPython.fragment]]). */
  def pythonFragment(humanLanguage: HumanLanguage): SyncPipeline[it.evadid.vm.code.abstractions.BeExpression, String] =
    step("be-to-python-fragment", "Write Python", "Python schreiben")(BeToPython.fragment(_, humanLanguage))

  /** The program as a Snap document with its meta information, names spelled in `humanLanguage` ([[BeToSnap.document]]). */
  def snapWriting(humanLanguage: HumanLanguage): SyncPipeline[ProgrammingStateBeExpression, (SnapScalaModel.Document, SnapStateMetaInformation)] =
    step("be-to-snap", "Write Snap", "Snap schreiben")(BeToSnap.document(_, humanLanguage))

  /** A result as converters report it: the output, or the failure as a conversion error. */
  def outcome[O](result: PipelineResult[O]): Either[it.evadid.vm.code.errors.ProgrammingConversionException, O] = result match {
    case PipelineResult.Succeeded(output, _) => Right(output)
    case PipelineResult.Failed(_, error, _) => Left(error.toConversionException)
  }
}
