package it.evadid.vm.pipeline

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.uml.UmlClassDiagram
import it.evadid.vm.BeProgram
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.javaexpression.JavaToExpression
import it.evadid.vm.conversion.parsed.ParsedProgramBuilder
import it.evadid.vm.conversion.pythonexpression.PythonToExpression
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel
import it.evadid.vm.pipeline.PipelineSteps.{pattern, step}
import it.evadid.vm.pipeline.ast.RawProgram
import it.evadid.vm.pipeline.javacode.{BeToJava, JavaCompilationUnit, JavaFrontend}
import it.evadid.vm.pipeline.layer.{Declarations, LanguageFrontend, ProgramDeclarations, SourceProgram, TextFrontend}
import it.evadid.vm.pipeline.layer.Phase.{Adjusted, Normalized, Parsed}
import it.evadid.vm.pipeline.names.UnifyNames
import it.evadid.vm.pipeline.neutral.{NeutralPatterns, NeutralProgram}
import it.evadid.vm.pipeline.pythoncode.{BeToPython, PythonFrontend, PythonModule}
import it.evadid.vm.pipeline.snapcode.{BeToSnap, SnapFrontend, SnapProgram, SnapToNeutral}
import it.evadid.vm.pipeline.uml.{JavaUmlClasses, PythonUmlClasses}
import it.evadid.vm.pipeline.views.LayoutFreeProgram
import it.evadid.workbook.interactions.programming.state.{ProgrammingStateBeExpression, SnapStateMetaInformation}
import it.evadid.workbook.interactions.programming.state.snap.{SnapCanvasLayout, SnapScalaModel}

/** Module 7: the routes, assembled in one place from the language frontends' layer steps
  * ([[it.evadid.vm.pipeline.layer.LanguageFrontend]]) and the language-independent steps after them. The layers'
  * order is fixed here ([[afterParsing]]); a frontend only supplies its steps. Raw Java to the shared tree:
  *
  * {{{
  * java.toNeutral andThen javaFromNeutral(environment)
  * // = JavaFrontend.parse andThen normalize andThen adjust andThen lower andThen neutralReading(environment) andThen javaBinding(environment)
  * }}}
  *
  * Each text reading keeps its Normalized layer and its neutral program per text ([[TextReading]]); the parsers keep
  * their trees per text ([[it.evadid.vm.pipeline.javacode.JavaProgramParser.parseModuleStep]]), and
  * [[it.evadid.vm.parsing.source.SourceParsing]] each source's results.
  */
object ControllerPipelines {
  /** A frontend's layers after reading, in their fixed order: Normalized, Adjusted, lowered. */
  def afterParsing(frontend: LanguageFrontend): SyncPipeline[frontend.Layer[Parsed], frontend.Lowered] =
    frontend.normalize.andThen(frontend.adjust).andThen(frontend.lower)

  /** A text frontend's routes with their per-layer caches, keyed by the text the layer was read from. */
  final class TextReading[F <: TextFrontend & Singleton](val frontend: F) {
    private val id = frontend.language.name.toLowerCase

    /** The Normalized layer of a read program, kept per text. */
    val normalize: SyncPipeline[SourceProgram[frontend.Node[Parsed]], SourceProgram[frontend.Node[Normalized]]] =
      frontend.normalize.cachedBy(_.source, Some(32))

    /** The neutral program of a read program, kept per text. */
    val fromParsed: SyncPipeline[SourceProgram[frontend.Node[Parsed]], NeutralProgram] =
      normalize.andThen(frontend.adjust).andThen(frontend.lower).cachedBy(_.source, Some(32))

    /** A text at the Normalized layer. */
    val normalized: SyncPipeline[String, SourceProgram[frontend.Node[Normalized]]] = frontend.parse.andThen(normalize)

    /** A text as its neutral program. */
    val toNeutral: SyncPipeline[String, NeutralProgram] = frontend.parse.andThen(fromParsed)

    /** A text as its layout-free Normalized program: two texts are the same program when these are equal; round trips
      * compare them.
      */
    val comparable: SyncPipeline[String, LayoutFreeProgram] = normalized.andThen(step(s"$id-comparable", s"Compare ${frontend.language}",
      s"${frontend.language} vergleichen")((read: SourceProgram[frontend.Node[Normalized]]) => LayoutFreeProgram.of(read.program, read.source)))
  }

  val java: TextReading[JavaFrontend.type] = TextReading(JavaFrontend)
  val python: TextReading[PythonFrontend.type] = TextReading(PythonFrontend)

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

  /** A text and the declarations its syntax tree holds. */
  final case class JavaDeclared(source: String, declarations: ProgramDeclarations)

  /** The classes, members and imports of a read Java text as written, which the structure editors and class diagrams
    * show. Cached by the text.
    */
  val javaDeclarations: SyncPipeline[SourceProgram[JavaCompilationUnit[Parsed]], JavaDeclared] = step("java-declarations",
    "Read the Java declarations", "Java-Deklarationen lesen")((read: SourceProgram[JavaCompilationUnit[Parsed]]) =>
    JavaDeclared(read.source, Declarations.of(read.source, read.program.classDefinitions.head))).cachedBy(_.source, Some(64))

  /** A Java text's classes as a UML diagram, read as written ([[it.evadid.vm.pipeline.uml.JavaUmlClasses]]). */
  val javaUmlDiagram: SyncPipeline[String, UmlClassDiagram] = JavaFrontend.parse.andThen(javaDeclarations).andThen(JavaUmlClasses.step)

  /** A text and the declarations its syntax tree holds. */
  final case class PythonDeclared(source: String, declarations: ProgramDeclarations)

  /** The classes, functions and module attributes of a read Python text, which the structure editors and class diagrams
    * show. Cached by the text.
    */
  val pythonDeclarations: SyncPipeline[SourceProgram[PythonModule[Parsed]], PythonDeclared] = step("python-declarations",
    "Read the Python declarations", "Python-Deklarationen lesen")((read: SourceProgram[PythonModule[Parsed]]) =>
    PythonDeclared(read.source, Declarations.of(read.source, read.program.globalCode.head))).cachedBy(_.source, Some(64))

  /** A Python text's module code and classes as UML boxes, read as written ([[PythonUmlClasses]]). */
  val pythonUmlDiagram: SyncPipeline[String, PythonUmlClasses.PythonUml] =
    PythonFrontend.parse.andThen(pythonDeclarations).andThen(PythonUmlClasses.step)

  /** Modules 5–6, the language-independent layer: the exercise's names, then the shared patterns. */
  def neutralReading(environment: ProgrammingEnvironment): SyncPipeline[NeutralProgram, NeutralProgram] =
    (pattern(UnifyNames(environment)) +: NeutralPatterns.all.map(pattern)).reduce(_.andThen(_))

  /** Binding to the shared tree, with what the binder recorded about the source. */
  def javaBinding(environment: ProgrammingEnvironment): SyncPipeline[NeutralProgram, (ProgrammingStateBeExpression, ParsedProgramBuilder.Result)] =
    step("java-binding", "Bind Java to the shared tree", "Java an den gemeinsamen Baum binden")(JavaToExpression.convert(_, environment))

  def pythonBinding(environment: ProgrammingEnvironment): SyncPipeline[NeutralProgram, (BeProgram, PythonToExpression.Details)] =
    step("python-binding", "Bind Python to the shared tree", "Python an den gemeinsamen Baum binden")(PythonToExpression.convert(_, environment))

  /** The reading routes from the neutral layer to the shared tree. */
  def javaFromNeutral(environment: ProgrammingEnvironment): SyncPipeline[NeutralProgram, (ProgrammingStateBeExpression, ParsedProgramBuilder.Result)] =
    neutralReading(environment).andThen(javaBinding(environment))

  def pythonFromNeutral(environment: ProgrammingEnvironment): SyncPipeline[NeutralProgram, (BeProgram, PythonToExpression.Details)] =
    neutralReading(environment).andThen(pythonBinding(environment))

  /** A Snap program read into the shared tree, with the canvas layout of its scripts. */
  final case class SnapRead(expression: BeStartProgram, canvasLayout: SnapCanvasLayout)

  /** A read Snap program as its neutral program, with its canvas layout. */
  val snapToNeutral: SyncPipeline[SnapProgram[Parsed], SnapToNeutral.Lowered] = afterParsing(SnapFrontend)

  def snapBinding(environment: ProgrammingEnvironment): SyncPipeline[SnapToNeutral.Lowered, SnapRead] =
    step("snap-binding", "Bind Snap to the shared tree", "Snap an den gemeinsamen Baum binden") { lowered =>
      lowered.typeConstraints.foreach(_.validate())
      SnapRead(BeStartProgram(ParsedProgramBuilder(AppLanguage.SnapLanguage, environment).build(lowered.program).expression), lowered.canvasLayout)
    }

  def snapFromNeutral(environment: ProgrammingEnvironment): SyncPipeline[SnapToNeutral.Lowered, SnapRead] =
    SnapFrontend.onProgram(neutralReading(environment)).andThen(snapBinding(environment))

  /** A Snap document with meta information to the shared tree. */
  def snapReading(environment: ProgrammingEnvironment): SyncPipeline[(SnapScalaModel.Document, SnapStateMetaInformation), SnapRead] =
    SnapFrontend.parse.andThen(snapToNeutral).andThen(snapFromNeutral(environment))

  /** Reading an already read native project uses the same layers. */
  def snapFromProject(environment: ProgrammingEnvironment): SyncPipeline[TurtleStitchProgramModel.Project, SnapRead] =
    SnapFrontend.fromProject.andThen(snapToNeutral).andThen(snapFromNeutral(environment))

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

  /** The output of `pipeline` for `input`; a failure is thrown as the conversion error it names. */
  def run[I, O](pipeline: SyncPipeline[I, O])(input: I): O = outcome(pipeline(input)).fold(error => throw error, identity)

  def outcome[O](result: PipelineResult[O]): Either[it.evadid.vm.code.errors.ProgrammingConversionException, O] = result match {
    case PipelineResult.Succeeded(output, _) => Right(output)
    case PipelineResult.Failed(_, error, _) => Left(error.toConversionException)
  }
}
