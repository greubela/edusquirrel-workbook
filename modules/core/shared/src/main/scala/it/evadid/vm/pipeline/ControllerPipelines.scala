package it.evadid.vm.pipeline

import it.evadid.vm.pipeline.layer.*

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.vm.BeProgram
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.javaexpression.JavaToExpression
import it.evadid.vm.conversion.parsed.ParsedProgramBuilder
import it.evadid.vm.conversion.pythonexpression.PythonToExpression
import it.evadid.vm.pipeline.ast.{GenericAstElement, NormalizedTree, Program, ProgramPart, RawProgram}
import it.evadid.vm.pipeline.intrinsics.ReadIntrinsicCalls
import it.evadid.vm.pipeline.javacode.{BeToJava, JavaCompilationUnit, JavaProgramParser, JavaToNeutral, MoveMainMethodsToGlobalCode, NormalizeJava, TextComparisonsToOperators}
import it.evadid.vm.pipeline.names.UnifyNames
import it.evadid.vm.pipeline.neutral.{NeutralPatterns, NeutralProgram}
import it.evadid.vm.pipeline.patterns.{AppliedPattern, SameTypePattern}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.snapexpression.SnapExpressionSupport
import it.evadid.vm.conversion.turtlestitchexpression.{TurtleStitchModelMapper, TurtleStitchProgramModel}
import it.evadid.vm.pipeline.snapcode.{BeToSnap, SnapToNeutral, SnapProgram, NormalizeSnap, AdjustSnapUnsupported}
import it.evadid.vm.pipeline.uml.{JavaUmlClasses, PythonUmlClasses}

import it.evadid.core.datastructures.uml.UmlClassDiagram
import it.evadid.workbook.interactions.programming.state.{ProgrammingStateBeExpression, SnapStateMetaInformation}
import it.evadid.workbook.interactions.programming.state.snap.{SnapCanvasLayout, SnapScalaModel}
import it.evadid.vm.pipeline.layer.PhaseRewrite
import it.evadid.vm.pipeline.layer.Phase.{Adjusted, Normalized, Parsed}
import it.evadid.vm.pipeline.pythoncode.{BeToPython, NormalizePython, PythonLibraryCode, PythonMemberVisibility, PythonModule, PythonProgramParser, PythonSourcePatterns, PythonToNeutral}

/** Module 7: the reading routes as compositions of the modules' steps. Each atomic step has one implementation; a
  * route is only their composition, e.g. raw Java to the shared tree:
  *
  * {{{
  * javaSyntax andThen javaPatterned andThen javaAdjust andThen javaLowering andThen neutralReading(Java, environment) andThen javaBinding(environment)
  * }}}
  *
  * Snap reads alike: `snapSyntax andThen snapNormalize andThen snapAdjust andThen snapLowering andThen snapFromNeutral(environment)` ([[snapReading]]).
  *
  * The text-keyed steps are cached ([[JavaProgramParser.parseModuleStep]]); [[it.evadid.vm.parsing.source.SourceParsing]]
  * keeps each source's results.
  */
object ControllerPipelines {
  /** A Java program's text and its trees (one module: the whole text). */
  /** A Java program's text and its trees at the layer `P` ([[it.evadid.vm.pipeline.layer.Phase]]). */
  final case class JavaRead[P](source: String, program: Program[JavaCompilationUnit[P]])

  private def step[I, O](id: String, english: String, german: String)(function: I => O): SyncPipeline[I, O] =
    Pipeline.syncFromFunction(PipelineStepInfo(id, english, german))(input => StepResult.Succeeded(function(input)))

  /** A pattern as a step on the part `tree` of its input `R`. */
  private def patternOn[R, T <: GenericAstElement](replacement: SameTypePattern[T])(tree: R => T, updated: (R, T) => R): SyncPipeline[R, R] =
    Pipeline.syncFromFunction(PipelineStepInfo(PipelineStepId(replacement.id), replacement.patternDescription))((input: R) =>
      AppliedPattern.applied(replacement, tree(input)) match {
        case StepResult.Succeeded(after, replaced) => StepResult.Succeeded(updated(input, after), replaced)
        case failed: StepResult.Failed => failed
      })

  /** A pattern as a step: the tree with the pattern applied. */
  def pattern[T <: GenericAstElement](replacement: SameTypePattern[T]): SyncPipeline[T, T] =
    patternOn[T, T](replacement)(identity, (_, after) => after)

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

  /** Modules 1–2: a Java text read into its syntax tree (Parsed); unreadable statements stay as nodes. */
  val javaSyntax: SyncPipeline[String, JavaRead[Parsed]] = step("java-syntax", "Read Java", "Java lesen") { text =>
    JavaRead(text, Program(AppLanguage.Java, classDefinitions = Vector(JavaProgramParser.parseModuleStep((ProgramPart.ClassDefinition, text))
      .toOption.getOrElse(throw IllegalStateException("Reading Java failed.")))))
  }

  /** A text and the declarations its syntax tree holds. */
  final case class JavaDeclared(source: String, declarations: ProgramDeclarations)

  /** The classes, members and imports of a read Java text as written, which the structure editors and class diagrams
    * show. Cached by the text.
    */
  val javaDeclarations: SyncPipeline[JavaRead[Parsed], JavaDeclared] = step("java-declarations", "Read the Java declarations",
    "Java-Deklarationen lesen")((read: JavaRead[Parsed]) => JavaDeclared(read.source, Declarations.of(read.source, read.program.classDefinitions.head)))
    .cachedBy(_.source, Some(64))

  /** A Java text's classes as a UML diagram, read as written ([[it.evadid.vm.pipeline.uml.JavaUmlClasses]]). */
  val javaUmlDiagram: SyncPipeline[String, UmlClassDiagram] = javaSyntax.andThen(javaDeclarations).andThen(JavaUmlClasses.step)

  /** A step that changes a Java program's layer ([[PhaseRewrite]]). */
  private def javaPhase[From, To](rewrite: PhaseRewrite[JavaCompilationUnit[From], JavaCompilationUnit[To]]): SyncPipeline[JavaRead[From], JavaRead[To]] =
    Pipeline.syncFromFunction(PipelineStepInfo(PipelineStepId(rewrite.id), rewrite.description))((read: JavaRead[From]) =>
      rewrite.rewrite(read.program) match {
        case StepResult.Succeeded(program, replaced) => StepResult.Succeeded(JavaRead(read.source, program), replaced)
        case failed: StepResult.Failed => failed
      })

  /** Module 4, the normalizing step: shorthand assignments become plain ones ([[NormalizeJava]]). */
  val javaNormalize: SyncPipeline[JavaRead[Parsed], JavaRead[Normalized]] = javaPhase(NormalizeJava)

  /** Module 4: classes' starts and static members become global code. */
  val javaGlobalCode: SyncPipeline[JavaRead[Normalized], JavaRead[Normalized]] = Pipeline.syncFromFunction(PipelineStepInfo(
    "java-move-main-methods-to-global-code", "Move main methods to global code", "main-Methoden in globalen Code verschieben"))(
    (read: JavaRead[Normalized]) => AppliedPattern.applied(MoveMainMethodsToGlobalCode[Normalized](Vector(read.source)), read.program) match {
      case StepResult.Succeeded(program, replaced) => StepResult.Succeeded(read.copy(program = program), replaced)
      case failed: StepResult.Failed => failed
    })

  /** Module 4: Java's own text comparisons that have a shared meaning become it. */
  val javaPatterns: SyncPipeline[JavaRead[Normalized], JavaRead[Normalized]] = onJavaProgram(TextComparisonsToOperators)

  /** The Normalized layer: a read Java program in the shared forms Java has (shorthand expanded, main methods moved,
    * Java's patterns applied); the normalized program and the adjusting step both start from it.
    */
  lazy val javaPatterned: SyncPipeline[JavaRead[Parsed], JavaRead[Normalized]] = javaNormalize.andThen(javaGlobalCode).andThen(javaPatterns)

  /** A pattern on a Normalized Java program as a step. */
  private def onJavaProgram(replacement: SameTypePattern[Program[JavaCompilationUnit[Normalized]]]): SyncPipeline[JavaRead[Normalized], JavaRead[Normalized]] =
    patternOn[JavaRead[Normalized], Program[JavaCompilationUnit[Normalized]]](replacement)(_.program, (read, program) => read.copy(program = program))

  /** The adjusting step: Java without a shared form becomes unsupported parts with their reasons
    * ([[it.evadid.vm.pipeline.javacode.AdjustJavaUnsupported]]); the lowering reads the rest.
    */
  val javaAdjust: SyncPipeline[JavaRead[Normalized], JavaRead[Adjusted]] = javaPhase(it.evadid.vm.pipeline.javacode.AdjustJavaUnsupported)

  /** Java's lowering to the neutral layer, from the Adjusted layer. */
  val javaLowering: SyncPipeline[JavaRead[Adjusted], NeutralProgram] = step("java-lowering", "Translate Java to the shared form",
    "Java in die gemeinsame Form übersetzen")(read => JavaToNeutral(read.source, read.program))

  /** A Java text as its normalized program: read up to the language patterns, positions erased. Two texts are the same
    * normalized program when these are equal; round trips compare them.
    */
  val javaNormalized: SyncPipeline[String, NormalizedTree] = javaSyntax.andThen(javaPatterned)
    .andThen(step("java-normalized", "Normalize Java", "Java normalisieren")((read: JavaRead[Normalized]) => NormalizedTree.of(read.program, read.source)))

  val javaToNeutral: SyncPipeline[String, NeutralProgram] = javaSyntax.andThen(javaPatterned).andThen(javaAdjust).andThen(javaLowering)

  /** A Python program's text as read (verbatim library definitions blanked, [[PythonLibraryCode]]) and its tree (one
    * module of global code).
    */
  final case class PythonRead[P](source: String, program: Program[PythonModule[P]])

  /** A Python text with its verbatim library definitions blanked, keeping offsets and lines ([[PythonLibraryCode]]):
    * they are their dependencies', not the program's.
    */
  val pythonLibraryCode: SyncPipeline[String, String] =
    step("python-library-code", "Leave out the library code", "Bibliothekscode auslassen")(PythonLibraryCode.masked)

  /** Modules 1–2: a Python text read into its syntax tree; unreadable lines stay as nodes. */
  val pythonSyntax: SyncPipeline[String, PythonRead[Parsed]] = pythonLibraryCode.andThen(step("python-syntax", "Read Python", "Python lesen") { (masked: String) =>
    PythonRead(masked, Program(AppLanguage.Python, globalCode = Vector(PythonProgramParser.parseModuleStep((ProgramPart.GlobalCode, masked))
      .toOption.getOrElse(throw IllegalStateException("Reading Python failed.")))))
  })

  private def pythonPhase[From, To](rewrite: PhaseRewrite[PythonModule[From], PythonModule[To]]): SyncPipeline[PythonRead[From], PythonRead[To]] =
    Pipeline.syncFromFunction(PipelineStepInfo(PipelineStepId(rewrite.id), rewrite.description))((read: PythonRead[From]) =>
      rewrite.rewrite(read.program) match {
        case StepResult.Succeeded(program, replaced) => StepResult.Succeeded(PythonRead(read.source, program), replaced)
        case failed: StepResult.Failed => failed
      })

  /** The normalizing step: Python's shorthand becomes its plain form ([[NormalizePython]]). */
  val pythonNormalize: SyncPipeline[PythonRead[Parsed], PythonRead[Normalized]] = pythonPhase(NormalizePython)

  /** Module 4: Python's own forms that have a shared meaning become it ([[PythonSourcePatterns]]). */
  val pythonPatterns: SyncPipeline[PythonRead[Normalized], PythonRead[Normalized]] = PythonSourcePatterns.all.map(replacement =>
    patternOn[PythonRead[Normalized], Program[PythonModule[Normalized]]](replacement)(_.program, (read, program) => read.copy(program = program)))
    .reduce(_.andThen(_))

  /** The Normalized layer: a read Python program in its canonical form with Python's patterns applied; the normalized
    * program and the adjusting step both start from it.
    */
  lazy val pythonPatterned: SyncPipeline[PythonRead[Parsed], PythonRead[Normalized]] = pythonNormalize.andThen(pythonPatterns)

  /** The adjusting step: Python without a shared form becomes unsupported parts with their reasons
    * ([[it.evadid.vm.pipeline.pythoncode.AdjustPythonUnsupported]]); the lowering reads the rest.
    */
  val pythonAdjust: SyncPipeline[PythonRead[Normalized], PythonRead[Adjusted]] = pythonPhase(it.evadid.vm.pipeline.pythoncode.AdjustPythonUnsupported)

  /** Python's lowering to the neutral layer, from the Adjusted layer, member names without their visibility prefix
    * ([[PythonMemberVisibility]]).
    */
  val pythonLowering: SyncPipeline[PythonRead[Adjusted], NeutralProgram] = step("python-lowering", "Translate Python to the shared form",
    "Python in die gemeinsame Form übersetzen")((read: PythonRead[Adjusted]) => PythonToNeutral(read.source, read.program))
    .andThen(step("python-member-visibility", "Read member visibility from Python names",
      "Sichtbarkeit von Membern aus Python-Namen lesen")(PythonMemberVisibility(_)))

  /** A Python text as its normalized program: read up to the language patterns, positions erased ([[javaNormalized]]). */
  val pythonNormalized: SyncPipeline[String, NormalizedTree] = pythonSyntax.andThen(pythonPatterned)
    .andThen(step("python-normalized", "Normalize Python", "Python normalisieren")((read: PythonRead[Normalized]) => NormalizedTree.of(read.program, read.source)))

  /** A text and the declarations its syntax tree holds. */
  final case class PythonDeclared(source: String, declarations: ProgramDeclarations)

  /** The classes, functions and module attributes of a read Python text, which the structure editors and class diagrams
    * show. Cached by the text.
    */
  val pythonDeclarations: SyncPipeline[PythonRead[Parsed], PythonDeclared] = step("python-declarations", "Read the Python declarations",
    "Python-Deklarationen lesen")((read: PythonRead[Parsed]) => PythonDeclared(read.source, Declarations.of(read.source, read.program.globalCode.head)))
    .cachedBy(_.source, Some(64))

  /** A Python text's module code and classes as UML boxes, read as written ([[PythonUmlClasses]]). */
  val pythonUmlDiagram: SyncPipeline[String, PythonUmlClasses.PythonUml] =
    pythonSyntax.andThen(pythonDeclarations).andThen(PythonUmlClasses.step)

  val pythonToNeutral: SyncPipeline[String, NeutralProgram] = pythonSyntax.andThen(pythonPatterned).andThen(pythonAdjust).andThen(pythonLowering)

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

  /** Native Snap syntax is retained even when its blocks have no shared form. */
  val snapSyntax: SyncPipeline[(SnapScalaModel.Document, SnapStateMetaInformation), SnapProgram[Parsed]] =
    step("snap-syntax", "Read Snap", "Snap lesen")((document, meta) => SnapProgram.fromDocument(document, meta))

  val snapNormalize: SyncPipeline[SnapProgram[Parsed], SnapProgram[Normalized]] =
    step("snap-normalize", "Normalize Snap", "Snap normalisieren")(NormalizeSnap(_))

  val snapAdjust: SyncPipeline[SnapProgram[Normalized], SnapProgram[Adjusted]] =
    step("snap-adjust-unsupported", "Check Snap support", "Snap-Unterstützung prüfen")(AdjustSnapUnsupported(_))

  val snapLowering: SyncPipeline[SnapProgram[Adjusted], SnapToNeutral.Lowered] =
    step("snap-lowering", "Translate Snap to the shared form", "Snap in die gemeinsame Form übersetzen")(SnapToNeutral(_))

  val snapFrontend: SyncPipeline[SnapProgram[Parsed], SnapToNeutral.Lowered] =
    snapNormalize.andThen(snapAdjust).andThen(snapLowering)

  /** Reading an already parsed native project uses the same frontend. */
  def snapFromProject(environment: ProgrammingEnvironment): SyncPipeline[TurtleStitchProgramModel.Project, SnapRead] =
    step("snap-syntax", "Read Snap", "Snap lesen")(SnapProgram.fromProject(_)).andThen(snapFrontend).andThen(snapFromNeutral(environment))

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
      lowered.typeConstraints.foreach(_.validate())
      SnapRead(BeStartProgram(ParsedProgramBuilder(AppLanguage.SnapLanguage, environment).build(lowered.program).expression), lowered.canvasLayout)
    }

  def snapFromNeutral(environment: ProgrammingEnvironment): SyncPipeline[SnapToNeutral.Lowered, SnapRead] =
    snapNeutralReading(environment).andThen(snapBinding(environment))

  /** A Snap document with meta information to the shared tree. */
  def snapReading(environment: ProgrammingEnvironment): SyncPipeline[(SnapScalaModel.Document, SnapStateMetaInformation), SnapRead] =
    snapSyntax.andThen(snapFrontend).andThen(snapFromNeutral(environment))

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

  /** One statement or value as Python ([[BeToPython.fragment]]); `withoutUnparsable` leaves unparsable source out. */
  def pythonFragment(humanLanguage: HumanLanguage, withoutUnparsable: Boolean = false): SyncPipeline[it.evadid.vm.code.abstractions.BeExpression, String] =
    step("be-to-python-fragment", "Write Python", "Python schreiben")(BeToPython.fragment(_, humanLanguage, withoutUnparsable))

  /** The program as a Snap document with its meta information, names spelled in `humanLanguage` ([[BeToSnap.document]]). */
  def snapWriting(humanLanguage: HumanLanguage): SyncPipeline[ProgrammingStateBeExpression, (SnapScalaModel.Document, SnapStateMetaInformation)] =
    step("be-to-snap", "Write Snap", "Snap schreiben")(BeToSnap.document(_, humanLanguage))

  /** A result as converters report it: the output, or the failure as a conversion error. */
  /** The output of `pipeline` for `input`; a failure is thrown as the conversion error it names. */
  def run[I, O](pipeline: SyncPipeline[I, O])(input: I): O = outcome(pipeline(input)).fold(error => throw error, identity)

  def outcome[O](result: PipelineResult[O]): Either[it.evadid.vm.code.errors.ProgrammingConversionException, O] = result match {
    case PipelineResult.Succeeded(output, _) => Right(output)
    case PipelineResult.Failed(_, error, _) => Left(error.toConversionException)
  }
}
