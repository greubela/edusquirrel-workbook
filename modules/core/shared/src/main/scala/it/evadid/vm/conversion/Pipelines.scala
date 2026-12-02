package it.evadid.vm.conversion

import it.evadid.vm.conversion.layer.*

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.uml.UmlClassDiagram
import it.evadid.vm.BeProgram
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.binding.JavaToExpression
import it.evadid.vm.conversion.binding.ParsedProgramBuilder
import it.evadid.vm.conversion.binding.PythonToExpression
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel
import it.evadid.vm.conversion.project.{RawModule, RawProgram}
import it.evadid.vm.conversion.layer.PipelineSteps.{pattern, step}
import it.evadid.vm.conversion.javacode.{BeToJava, JavaCompilationUnit, JavaFrontend}
import it.evadid.vm.conversion.layer.{Declarations, LanguageFrontend, ProgramDeclarations, SourceProgram, TextFrontend}
import it.evadid.vm.conversion.layer.Phase.{Adjusted, Normalized, Parsed}
import it.evadid.vm.conversion.neutral.UnifyNames
import it.evadid.vm.conversion.neutral.{NeutralPatterns, NeutralProgram}
import it.evadid.vm.conversion.pythoncode.{BeToPython, PythonFrontend, PythonModule}
import it.evadid.vm.conversion.snapcode.{BeToSnap, SnapFrontend, SnapProgram, SnapToNeutral}
import it.evadid.vm.conversion.views.{JavaUmlClasses, PythonUmlClasses}
import it.evadid.vm.conversion.views.LayoutFreeProgram
import it.evadid.workbook.interactions.programming.state.{ProgrammingStateBeExpression, SnapStateMetaInformation}
import it.evadid.workbook.interactions.programming.state.snap.{SnapCanvasLayout, SnapScalaModel}

/** Module 7: the routes, assembled in one place from the language frontends' layer steps
  * ([[it.evadid.vm.conversion.layer.LanguageFrontend]]) and the language-independent steps after them. The layers'
  * order is fixed here ([[afterParsing]]); a frontend only supplies its steps. Raw Java to the shared tree:
  *
  * {{{
  * java.toNeutral andThen javaFromNeutral(environment)
  * // = JavaFrontend.parse andThen normalize andThen adjust andThen lower andThen neutralReading(environment) andThen javaBinding(environment)
  * }}}
  *
  * Each text reading keeps its Normalized layer and its neutral program per text ([[TextReading]]); the parsers keep
  * their trees per text ([[it.evadid.vm.conversion.javacode.JavaProgramParser.parseModuleStep]]), and
  * [[it.evadid.vm.parsing.source.SourceParsing]] each source's results.
  */
private[vm] object Pipelines {
  /** A frontend's layers after reading, in their fixed order: Normalized, Adjusted, lowered. */
  def afterParsing(frontend: LanguageFrontend): SyncPipeline[frontend.Layer[Parsed], frontend.Lowered] =
    frontend.normalize.andThen(frontend.adjust).andThen(frontend.lower)

  /** A text frontend's routes with their per-layer caches, keyed by the text the layer was read from. */
  final class TextReading[F <: TextFrontend & Singleton](val frontend: F) {
    private val id = frontend.language.name.toLowerCase

    /** The Normalized layer of a read program, kept per text. */
    val normalize: SyncPipeline[SourceProgram[frontend.Node[Parsed]], SourceProgram[frontend.Node[Normalized]]] =
      frontend.normalize.cachedBy(_.texts, Some(32))

    /** The neutral program of a read program, kept per text. */
    val fromParsed: SyncPipeline[SourceProgram[frontend.Node[Parsed]], NeutralProgram] =
      normalize.andThen(frontend.adjust).andThen(frontend.lower).cachedBy(_.texts, Some(32))

    /** A text at the Normalized layer. */
    val normalized: SyncPipeline[Vector[RawModule], SourceProgram[frontend.Node[Normalized]]] = frontend.parse.andThen(normalize)

    /** A text as its neutral program. */
    val toNeutral: SyncPipeline[Vector[RawModule], NeutralProgram] = frontend.parse.andThen(fromParsed)

    /** A text as its layout-free Normalized program: two texts are the same program when these are equal; round trips
      * compare them.
      */
    val comparable: SyncPipeline[Vector[RawModule], LayoutFreeProgram] = normalized.andThen(step(s"$id-comparable", s"Compare ${frontend.language}",
      s"${frontend.language} vergleichen")((read: SourceProgram[frontend.Node[Normalized]]) => LayoutFreeProgram.of(read.program, read.texts)))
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
  val pythonDeclarations: SyncPipeline[SourceProgram[PythonModule[Parsed]], PythonDeclared] = step("python-declarations",
    "Read the Python declarations", "Python-Deklarationen lesen") { (read: SourceProgram[PythonModule[Parsed]]) =>
    val module = read.program.globalCode.head
    PythonDeclared(read.textOf(module), Declarations.of(read.textOf(module), module))
  }.cachedBy(_.texts, Some(64))

  /** A Python text's module code and classes as UML boxes, read as written ([[PythonUmlClasses]]). */
  val pythonUmlDiagram: SyncPipeline[String, PythonUmlClasses.PythonUml] =
    PythonFrontend.parse.andThen(pythonDeclarations).andThen(PythonUmlClasses.step).adaptedFrom(PythonFrontend.single)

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

  /** One statement or value as Java ([[BeToJava.fragment]]). */
  def javaFragment(humanLanguage: HumanLanguage): SyncPipeline[it.evadid.vm.code.abstractions.BeExpression, String] =
    step("be-to-java-fragment", "Write Java", "Java schreiben")(BeToJava.fragment(_, humanLanguage))

  /** A program as one Python module as execution runs it, startup as it is ([[BeToPython.script]]). */
  val pythonForExecution: SyncPipeline[it.evadid.vm.code.abstractions.BeExpression, String] =
    step("be-to-python-script", "Write Python to run", "Python zum Ausführen schreiben")(BeToPython.script(_, it.evadid.core.datastructures.language.AppLanguage.English))

  /** One statement or value as Python ([[BeToPython.fragment]]); `withoutUnparsable` leaves unparsable source out. */
  def pythonFragment(humanLanguage: HumanLanguage, withoutUnparsable: Boolean = false): SyncPipeline[it.evadid.vm.code.abstractions.BeExpression, String] =
    step("be-to-python-fragment", "Write Python", "Python schreiben")(BeToPython.fragment(_, humanLanguage, withoutUnparsable))

  /** The program as a Snap document with its meta information, names spelled in `humanLanguage` ([[BeToSnap.document]]). */
  def snapWriting(humanLanguage: HumanLanguage): SyncPipeline[ProgrammingStateBeExpression, (SnapScalaModel.Document, SnapStateMetaInformation)] =
    step("be-to-snap", "Write Snap", "Snap schreiben")(BeToSnap.document(_, humanLanguage))

  /** The frontends that read a program's modules, each with its route to the neutral layer. */
  private val readings: Vector[(LanguageFrontend, SyncPipeline[Vector[RawModule], NeutralProgram])] = Vector(
    JavaFrontend -> java.toNeutral,
    PythonFrontend -> python.toNeutral,
    SnapFrontend -> SnapFrontend.fromModules.andThen(snapToNeutral).andThen(SnapFrontend.neutral))

  /** A program at the language-independent layer: each language's part, in the order the languages first appear, and
    * the program's dependencies. The parts share one node family; binding keeps each part's language.
    */
  final case class NeutralRead(parts: Vector[(ProgrammingLanguage, NeutralProgram)], dependencies: Set[it.evadid.vm.code.defining.BeDependency]) {
    def languages: Vector[ProgrammingLanguage] = parts.map(_._1)

    /** The merged program. */
    def program: NeutralProgram = NeutralProgram(parts.flatMap(_._2.statements))
  }

  /** `program` with what its modules' meta information holds and their text cannot show: the visibilities of members
    * and classes (Python's package-private members, [[it.evadid.vm.conversion.project.ModuleMeta]]).
    */
  private def withMeta(program: NeutralProgram, modules: Vector[RawModule]): NeutralProgram = {
    val visibilities = modules.flatMap(_.meta.visibilities).toMap
    if visibilities.isEmpty then program
    else it.evadid.vm.conversion.neutral.NeutralTree.withVisibility(program)(it.evadid.vm.code.defining.BeVisibility.lookup(visibilities))
  }

  private val mergeInfo = PipelineStepInfo("neutral-merge", "Merge the modules", "Die Module zusammenführen")

  /** Layer 4: a program's modules, each language's modules read by its frontend (cached per module texts), with what
    * their meta information holds ([[withMeta]]), merged into one neutral program, the languages in the order they first
    * appear. A module of a kind no frontend reads fails.
    */
  val rawToNeutral: SyncPipeline[RawProgram, NeutralRead] = new SyncPipeline[RawProgram, NeutralRead] {
    override val steps: Vector[PipelineStepInfo] = readings.flatMap(_._2.steps) :+ mergeInfo

    override def apply(raw: RawProgram): PipelineResult[NeutralRead] = {
      val groups = raw.modules.groupBy(module => readings.indexWhere(_._1.kinds(module.format.kind)))
      groups.get(-1) match {
        case Some(unread) => PipelineResult.Failed(mergeInfo.id, PipelineDiagnostic(PipelineMessage(
          s"No reader reads ${unread.map(_.format.kind.persistedName).distinct.mkString(", ")} modules.",
          s"Kein Leser liest Module der Art ${unread.map(_.format.kind.persistedName).distinct.mkString(", ")}.")))
        case None =>
          val ordered = raw.modules.map(module => readings.indexWhere(_._1.kinds(module.format.kind))).distinct
          ordered.foldLeft[PipelineResult[NeutralRead]](PipelineResult.Succeeded(NeutralRead(Vector.empty, raw.dependencies))) { (done, index) =>
            Pipeline.continue(done)(read => Pipeline.continue(readings(index)._2(groups(index)))(program =>
              PipelineResult.Succeeded(read.copy(parts = read.parts :+ (readings(index)._1.language -> withMeta(program, groups(index)))))))
          }
      }
    }
  }.cached(Some(16))

  private val bindInfo = PipelineStepInfo("bind", "Bind the program to the shared tree", "Das Programm an den gemeinsamen Baum binden")

  /** Layer 5: a program in `environment`, read and merged ([[rawToNeutral]]), passed through the language-independent
    * reading ([[neutralReading]], each part, as it renames and rewrites node by node) and bound, with the program's
    * dependencies: a program of one language by its language's binder, one of several languages part by part in one
    * context ([[ParsedProgramBuilder.bindParts]]).
    */
  def rawToBe(environment: ProgrammingEnvironment): SyncPipeline[RawProgram, ReadProgram] = {
    val reading = neutralReading(environment)
    val independent = new SyncPipeline[NeutralRead, NeutralRead] {
      override val steps: Vector[PipelineStepInfo] = reading.steps
      override def apply(read: NeutralRead): PipelineResult[NeutralRead] =
        read.parts.foldLeft[PipelineResult[NeutralRead]](PipelineResult.Succeeded(read.copy(parts = Vector.empty))) { case (done, (language, part)) =>
          Pipeline.continue(done)(sofar => Pipeline.continue(reading(part))(program =>
            PipelineResult.Succeeded(sofar.copy(parts = sofar.parts :+ (language -> program)))))
        }
    }
    rawToNeutral.andThen(independent).andThen(Pipeline.syncFromFunction(bindInfo)((read: NeutralRead) => read.parts match {
      case Vector() => StepResult.Failed(PipelineDiagnostic(PipelineMessage("The program has no modules.", "Das Programm hat keine Module.")))
      case Vector((language, program)) =>
        val (expression, origins) = bound(language, environment, program)
        StepResult.Succeeded(ReadProgram(ProgrammingStateBeExpression.of(expression, read.dependencies), Vector.empty, origins))
      case parts =>
        val built = ParsedProgramBuilder.bindParts(parts.map((language, program) => ParsedProgramBuilder(language, environment) -> program),
          environment, readsSnap = parts.exists(_._1 == AppLanguage.SnapLanguage))
        StepResult.Succeeded(ReadProgram(ProgrammingStateBeExpression.of(BeStartProgram(built.expression), read.dependencies), Vector.empty, built.sourceOrigins))
    }))
  }

  /** [[rawToBe]] in an environment, kept per program and environment. */
  val rawToBeIn: SyncPipeline[(RawProgram, ProgrammingEnvironment), ReadProgram] =
    new SyncPipeline[(RawProgram, ProgrammingEnvironment), ReadProgram] {
      override val steps: Vector[PipelineStepInfo] = rawToBe(ProgrammingEnvironment.all).steps
      override def apply(input: (RawProgram, ProgrammingEnvironment)): PipelineResult[ReadProgram] =
        rawToBe(input._2)(input._1) match {
          case PipelineResult.Succeeded(read, warnings) => PipelineResult.Succeeded(read.copy(appliedPatterns = AppliedPattern.from(warnings)), warnings)
          case failed: PipelineResult.Failed => failed
        }
    }.cached(Some(16))

  private val textInfo = PipelineStepInfo("text-modules", "Take the text modules", "Die Textmodule nehmen")

  /** The modules of a program in one text language, or why it is not one. */
  private def textModules(raw: RawProgram): StepResult[(TextFrontend, Vector[RawModule])] =
    Vector[TextFrontend](JavaFrontend, PythonFrontend).find(frontend => raw.modules.nonEmpty && raw.modules.forall(module => frontend.kinds(module.format.kind)))
      .fold(StepResult.Failed(PipelineDiagnostic(PipelineMessage("Only programs of Java or Python modules of one language have a text layer.",
        "Nur Programme aus Java- oder Python-Modulen einer Sprache haben eine Textebene.")))) (frontend => StepResult.Succeeded(frontend -> raw.modules))

  /** A program of one text language as its layout-free Normalized program ([[TextReading.comparable]]). */
  val rawComparable: SyncPipeline[RawProgram, LayoutFreeProgram] = new SyncPipeline[RawProgram, LayoutFreeProgram] {
    override val steps: Vector[PipelineStepInfo] = textInfo +: java.comparable.steps
    override def apply(raw: RawProgram): PipelineResult[LayoutFreeProgram] =
      Pipeline.continue(PipelineResult.of(textInfo.id, textModules(raw))) {
        case (JavaFrontend, modules) => java.comparable(modules)
        case (_, modules) => python.comparable(modules)
      }
  }

  /** The declarations of a program of one text language as written, each module's merged in module order. */
  val rawDeclarations: SyncPipeline[RawProgram, ProgramDeclarations] = new SyncPipeline[RawProgram, ProgramDeclarations] {
    override val steps: Vector[PipelineStepInfo] = textInfo +: javaDeclarations.steps
    override def apply(raw: RawProgram): PipelineResult[ProgramDeclarations] =
      Pipeline.continue(PipelineResult.of(textInfo.id, textModules(raw))) { (frontend, modules) =>
        modules.foldLeft[PipelineResult[ProgramDeclarations]](PipelineResult.Succeeded(ProgramDeclarations(Vector.empty))) { (done, module) =>
          Pipeline.continue(done)(merged => Pipeline.continue(frontend match {
            case JavaFrontend => JavaFrontend.parse.andThen(javaDeclarations)(Vector(module)).map(_.declarations)
            case _ => PythonFrontend.parse.andThen(pythonDeclarations)(Vector(module)).map(_.declarations)
          })(declarations => PipelineResult.Succeeded(ProgramDeclarations(merged.classes ++ declarations.classes,
            merged.functions ++ declarations.functions, merged.attributes ++ declarations.attributes, merged.preamble ++ declarations.preamble))))
        }
      }
  }

  /** `program` bound by `language`'s binder, with where its bound parts come from. */
  private def bound(language: ProgrammingLanguage, environment: ProgrammingEnvironment, program: NeutralProgram)
      : (it.evadid.vm.code.abstractions.BeExpression, Map[it.evadid.vm.parsing.source.SourceIdentity[it.evadid.vm.code.abstractions.BeExpression], it.evadid.vm.parsing.source.SourceSpan]) =
    language match {
      case AppLanguage.Java =>
        val (state, result) = JavaToExpression.convert(program, environment)
        state.expression -> result.sourceOrigins
      case AppLanguage.Python =>
        val (bound, details) = PythonToExpression.convert(program, environment)
        bound.fullProgram -> details.sourceOrigins
      case _ =>
        val built = ParsedProgramBuilder(language, environment).build(program)
        BeStartProgram(built.expression) -> built.sourceOrigins
    }

}
