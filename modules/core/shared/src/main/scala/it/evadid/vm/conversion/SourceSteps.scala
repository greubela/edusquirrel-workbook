package it.evadid.vm.conversion

import it.evadid.vm.conversion.layer.*

import it.evadid.core.datastructures.uml.UmlClassDiagram
import it.evadid.vm.conversion.project.{RawModule, RawProgram}
import it.evadid.vm.conversion.layer.PipelineSteps.step
import it.evadid.vm.conversion.javacode.{JavaCompilationUnit, JavaFrontend}
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.pythoncode.{PythonFrontend, PythonModule}
import it.evadid.vm.conversion.views.{JavaUmlClasses, PythonUmlClasses}
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel

/** The steps that read a source as written, beside the reading route ([[Pipelines]]): tokens, the tolerant structure of
  * text that may be unfinished, Snap's XML document, and the declarations and class diagrams of a syntax tree. The
  * per-source readers ([[it.evadid.vm.parsing.source.SourceParsing]]) and editors' views run them.
  */
private[vm] object SourceSteps {
  /** A text and its tokens ([[it.evadid.vm.parsing.source.SourceTokens]]). */
  final case class TokensRead(source: String, tokens: Seq[it.evadid.vm.parsing.source.SourceTokens.Token])

  /** Java's tokens; the structure step and the calls a text makes ([[it.evadid.vm.parsing.source.SourceCalls]]) read them.
    * Cached by the text.
    */
  val javaTokens: SyncPipeline[String, TokensRead] =
    step("java-tokens", PipelineLayer.Parsed, "Read the Java tokens", "Java-Tokens lesen")((text: String) =>
      TokensRead(text, it.evadid.vm.parsing.source.SourceTokens.lex(text, python = false))).cachedBy(identity, Some(32))

  /** Python's tokens, cached by the text. */
  val pythonTokens: SyncPipeline[String, TokensRead] =
    step("python-tokens", PipelineLayer.Parsed, "Read the Python tokens", "Python-Tokens lesen")((text: String) =>
      TokensRead(text, it.evadid.vm.parsing.source.SourceTokens.lex(text, python = true))).cachedBy(identity, Some(32))

  /** Step 1 for Java: tolerant declarations (classes, members, bracket balance) of text that may be unfinished, which
    * editors and the class hoisting of raw text read ([[it.evadid.vm.parsing.source.JavaSourceStructured]]).
    */
  val javaStructure: SyncPipeline[String, it.evadid.vm.parsing.source.JavaSourceStructured] = javaTokens.andThen(
    step("java-structure", PipelineLayer.Parsed, "Find the Java declarations", "Java-Deklarationen finden")((read: TokensRead) =>
      it.evadid.vm.parsing.source.JavaStructureStep(read.source, read.tokens)))

  /** Step 1 for Python: tolerant lines and declarations ([[it.evadid.vm.parsing.source.PythonSourceStructured]]). */
  val pythonStructure: SyncPipeline[String, it.evadid.vm.parsing.source.PythonSourceStructured] = pythonTokens.andThen(
    step("python-structure", PipelineLayer.Parsed, "Find the Python declarations", "Python-Deklarationen finden")((read: TokensRead) =>
      it.evadid.vm.parsing.source.PythonStructureStep(read.source, read.tokens)))

  /** Step 1 for Snap: the XML text's lexical structure ([[it.evadid.vm.parsing.source.SnapSourceStructured]]). */
  val snapStructure: SyncPipeline[String, it.evadid.vm.parsing.source.SnapSourceStructured] =
    step("snap-structure", PipelineLayer.Parsed, "Find the Snap XML structure", "Snap-XML-Struktur finden")(it.evadid.vm.parsing.source.SnapSourceStructured.lex)

  /** Step 2 for Snap: the document's XML nodes, or where the XML is broken. */
  val snapDocument: SyncPipeline[it.evadid.vm.parsing.source.SnapSourceStructured,
      Either[it.evadid.vm.parsing.source.SyntaxFailure, Vector[SnapScalaModel.Node]]] =
    step("snap-document", PipelineLayer.Parsed, "Read the Snap XML", "Snap-XML lesen")(it.evadid.vm.parsing.source.SnapDocumentStep(_))

  /** A text and the declarations its syntax tree holds. */
  final case class JavaDeclared(source: String, declarations: ProgramDeclarations)

  /** The classes, members and imports of a read Java text as written, which the structure editors and class diagrams
    * show. Cached by the text.
    */
  val javaDeclarations: SyncPipeline[SourceProgram[JavaCompilationUnit[Parsed]], JavaDeclared] = step("java-declarations", PipelineLayer.Parsed,
    "Read the Java declarations", "Java-Deklarationen lesen") { (read: SourceProgram[JavaCompilationUnit[Parsed]]) =>
    val unit = read.program.classDefinitions.head
    JavaDeclared(read.textOf(unit), Declarations.of(read.textOf(unit), unit))
  }.cachedBy(_.texts, Some(64))

  /** A Java text's classes as a UML diagram, read as written ([[it.evadid.vm.conversion.views.JavaUmlClasses]]). */
  val javaUmlDiagram: SyncPipeline[String, UmlClassDiagram] =
    JavaFrontend.parse.andThen(javaDeclarations).andThen(JavaUmlClasses.step).adaptedFrom(JavaFrontend.single)

  /** A text and the declarations its syntax tree holds. */
  final case class PythonDeclared(source: String, declarations: ProgramDeclarations)

  /** The classes, functions and module attributes of a read Python text, which the structure editors and class diagrams
    * show. Cached by the text.
    */
  val pythonDeclarations: SyncPipeline[SourceProgram[PythonModule[Parsed]], PythonDeclared] = step("python-declarations", PipelineLayer.Parsed,
    "Read the Python declarations", "Python-Deklarationen lesen") { (read: SourceProgram[PythonModule[Parsed]]) =>
    val module = read.program.globalCode.head
    PythonDeclared(read.textOf(module), Declarations.of(read.textOf(module), module))
  }.cachedBy(_.texts, Some(64))

  /** A Python text's module code and classes as UML boxes, read as written ([[PythonUmlClasses]]). */
  val pythonUmlDiagram: SyncPipeline[String, PythonUmlClasses.PythonUml] =
    PythonFrontend.parse.andThen(pythonDeclarations).andThen(PythonUmlClasses.step).adaptedFrom(PythonFrontend.single)

  /** The declarations of each module of a program in one text language as written, in module order. */
  val rawModuleDeclarations: SyncPipeline[RawProgram, Vector[(RawModule, ProgramDeclarations)]] =
    new SyncPipeline[RawProgram, Vector[(RawModule, ProgramDeclarations)]] {
      override val steps: Vector[PipelineStepInfo] = Pipelines.textInfo +: javaDeclarations.steps
      override def apply(raw: RawProgram): PipelineResult[Vector[(RawModule, ProgramDeclarations)]] =
        Pipeline.continue(PipelineResult.of(Pipelines.textInfo, Pipelines.textModules(raw))) { (frontend, modules) =>
          modules.foldLeft[PipelineResult[Vector[(RawModule, ProgramDeclarations)]]](PipelineResult.Succeeded(Vector.empty)) { (done, module) =>
            Pipeline.continue(done)(sofar => frontend match {
              case JavaFrontend => JavaFrontend.parse.andThen(javaDeclarations)(Vector(module)).map(read => sofar :+ (module -> read.declarations))
              case _ => PythonFrontend.parse.andThen(pythonDeclarations)(Vector(module)).map(read => sofar :+ (module -> read.declarations))
            })
          }
        }
    }

  /** The declarations of a program of one text language as written, each module's merged in module order. */
  val rawDeclarations: SyncPipeline[RawProgram, ProgramDeclarations] = new SyncPipeline[RawProgram, ProgramDeclarations] {
    override val steps: Vector[PipelineStepInfo] = rawModuleDeclarations.steps
    override def apply(raw: RawProgram): PipelineResult[ProgramDeclarations] = rawModuleDeclarations(raw).map(_.map(_._2)
      .foldLeft(ProgramDeclarations(Vector.empty))((merged, declarations) => ProgramDeclarations(merged.classes ++ declarations.classes,
        merged.functions ++ declarations.functions, merged.attributes ++ declarations.attributes, merged.preamble ++ declarations.preamble)))
  }
}
