package it.evadid.vm.conversion

import it.evadid.vm.conversion.layer.*

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.binding.JavaToExpression
import it.evadid.vm.conversion.binding.ParsedProgramBuilder
import it.evadid.vm.conversion.binding.PythonToExpression
import it.evadid.vm.conversion.project.{RawModule, RawProgram}
import it.evadid.vm.conversion.layer.PipelineSteps.{pattern, step}
import it.evadid.vm.conversion.javacode.JavaFrontend
import it.evadid.vm.conversion.layer.{LanguageFrontend, SourceProgram, TextFrontend}
import it.evadid.vm.conversion.layer.Phase.{Adjusted, Normalized, Parsed}
import it.evadid.vm.conversion.neutral.{NeutralPatterns, NeutralProgram}
import it.evadid.vm.conversion.pythoncode.PythonFrontend
import it.evadid.vm.conversion.snapcode.{SnapFrontend, SnapProgram}
import it.evadid.vm.conversion.views.LayoutFreeProgram
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression

/** Module 7: the routes, assembled in one place from the language frontends' layer steps
  * ([[it.evadid.vm.conversion.layer.LanguageFrontend]]) and the language-independent steps after them. The layers'
  * order is fixed here ([[afterParsing]]); a frontend only supplies its steps. Raw Java to the shared tree:
  *
  * {{{
  * rawToBe
  * // = each language's modules: parse andThen normalize andThen adjust andThen lower; merged;
  * //   neutralReading on each part; bound by each part's language with the program's dependencies
  * }}}
  *
  * Each text reading keeps its Normalized layer and its neutral program per text ([[TextReading]]); the parsers keep
  * their trees per text ([[it.evadid.vm.conversion.javacode.JavaProgramParser.parseModuleStep]]). A program's reading
  * is kept per program ([[rawToBe]]), a Snap project's per document and meta information ([[snapDocumentToBe]]); both
  * bind by one step ([[bind]]).
  */
private[conversion] object Pipelines {
  private val bindInfo = PipelineStepInfo("bind", PipelineLayer.BeExpression, "Bind the program to the shared tree", "Das Programm an den gemeinsamen Baum binden")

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
    val comparable: SyncPipeline[Vector[RawModule], LayoutFreeProgram] = normalized.andThen(step(s"$id-comparable", PipelineLayer.Normalized, s"Compare ${frontend.language}",
      s"${frontend.language} vergleichen")((read: SourceProgram[frontend.Node[Normalized]]) => LayoutFreeProgram.of(read.program, read.texts)))
  }

  val java: TextReading[JavaFrontend.type] = TextReading(JavaFrontend)
  val python: TextReading[PythonFrontend.type] = TextReading(PythonFrontend)

  /** Modules 5–6, the language-independent layer: the shared patterns. */
  val neutralReading: SyncPipeline[NeutralProgram, NeutralProgram] =
    NeutralPatterns.all.map(pattern(PipelineLayer.LanguageIndependent)).reduce(_.andThen(_))

  /** A program at the language-independent layer: each language's part, in the order the languages first appear, and
    * the program's dependencies. The parts share one node family; binding keeps each part's language.
    */
  final case class NeutralRead(parts: Vector[(ProgrammingLanguage, NeutralProgram)], dependencies: Set[it.evadid.vm.code.defining.BeDependency]) {
    def languages: Vector[ProgrammingLanguage] = parts.map(_._1)

    /** The merged program. */
    def program: NeutralProgram = NeutralProgram(parts.flatMap(_._2.statements))
  }

  /** Layer 5's one binding, of a program's modules ([[rawToBe]]) and of a Snap project ([[snapToBe]]): the parts of a
    * program after the language-independent reading bound with the program's dependencies, which its library calls bind
    * to: a program of one language by its language's binder, one of several languages part by part in one context
    * ([[ParsedProgramBuilder.bindParts]]). The result has where the bound parts come from, the source functions and the
    * libraries the program calls ([[ReadProgram.calledLibraries]]).
    */
  private val bind: SyncPipeline[NeutralRead, ReadProgram] = Pipeline.syncFromFunction(bindInfo)((read: NeutralRead) => read.parts match {
    case Vector() => StepResult.Failed(PipelineDiagnostic(PipelineMessage("The program has no modules.", "Das Programm hat keine Module.")))
    case Vector((language, program)) =>
      val (expression, origins, functions, missing) = bound(language, read.dependencies, program)
      StepResult.Succeeded(ReadProgram(ProgrammingStateBeExpression.of(expression, read.dependencies), Vector.empty, origins, functions,
        calledLibraries(expression, missing)))
    case parts =>
      val built = ParsedProgramBuilder.bindParts(parts.map((language, program) => ParsedProgramBuilder(language) -> program),
        read.dependencies, readsSnap = parts.exists(_._1 == AppLanguage.SnapLanguage))
      StepResult.Succeeded(ReadProgram(ProgrammingStateBeExpression.of(BeStartProgram(built.expression), read.dependencies), Vector.empty,
        built.sourceOrigins, built.sourceFunctions, calledLibraries(built.expression, built.missingLibraries)))
  })

  private def calledLibraries(expression: it.evadid.vm.code.abstractions.BeExpression, missing: Set[BeDependency]): Set[BeDependency] =
    KnownDependencies.calledIn(expression).toSet ++ missing

  /** Snap's reading from its Parsed layer to the neutral program ([[afterParsing]]), as [[TextReading.fromParsed]] is
    * Java's and Python's: a program's Snap module ([[readings]]) and a Snap project ([[snapToBe]]) are read by it.
    */
  val snapFromParsed: SyncPipeline[SnapProgram[Parsed], NeutralProgram] = afterParsing(SnapFrontend)

  /** A read Snap program bound to the shared tree: Snap's reading ([[snapFromParsed]]), the language-independent
    * reading and [[bind]] with the dependencies of its meta information, as [[rawToBe]] reads a program's Snap module.
    */
  val snapToBe: SyncPipeline[SnapProgram[Parsed], ReadProgram] = new SyncPipeline[SnapProgram[Parsed], ReadProgram] {
    private val reading = snapFromParsed.andThen(neutralReading)
    override val steps: Vector[PipelineStepInfo] = reading.steps ++ bind.steps
    override def apply(program: SnapProgram[Parsed]): PipelineResult[ReadProgram] = Pipeline.continue(reading(program))(neutral =>
      bind(NeutralRead(Vector(AppLanguage.SnapLanguage -> neutral), program.project.meta.availableDependencies)))
  }

  /** A Snap document with its meta information read to the shared tree: Snap's parse step, then [[snapToBe]]; kept per
    * document and meta information, so per Snap state.
    */
  val snapDocumentToBe: SyncPipeline[SnapFrontend.Input, ReadProgram] = SnapFrontend.parse.andThen(snapToBe).cached(Some(32))

  /** The patterns reading `language` may apply, per layer in pipeline order: its frontend's, then the shared ones of the
    * language-independent layer ([[neutralReading]]), each layer's in the order they apply.
    */
  def readingPatterns(language: ProgrammingLanguage): Vector[LayerPatterns] =
    LayerPatterns.joined(readings.map(_._1).filter(_.language == language).flatMap(_.patterns) :+ NeutralPatterns.patterns)

  /** The frontends that read a program's modules, each with its route to the neutral layer. */
  private val readings: Vector[(LanguageFrontend, SyncPipeline[Vector[RawModule], NeutralProgram])] = Vector(
    JavaFrontend -> java.toNeutral,
    PythonFrontend -> python.toNeutral,
    SnapFrontend -> SnapFrontend.fromModules.andThen(snapFromParsed))

  /** `program` with what its modules' meta information holds and their text cannot show: the visibilities of members
    * and classes (Python's package-private members, [[it.evadid.vm.conversion.project.ModuleMeta]]) and the names of
    * overloads (Python's `draw_1` for `draw`).
    */
  private def withMeta(program: NeutralProgram, modules: Vector[RawModule]): NeutralProgram = {
    val visibilities = modules.flatMap(_.meta.visibilities).toMap
    val overloads = modules.flatMap(_.meta.overloads).toMap
    val visible = if visibilities.isEmpty then program
      else it.evadid.vm.conversion.neutral.NeutralTree.withVisibility(program)(it.evadid.vm.code.defining.BeVisibility.lookup(visibilities))
    // Visibilities are kept by the names as written; overloads then take their shared names.
    if overloads.isEmpty then visible else it.evadid.vm.conversion.neutral.NeutralTree.withFunctionNames(visible)(overloads)
  }

  private val mergeInfo = PipelineStepInfo("neutral-merge", PipelineLayer.LanguageIndependent, "Merge the modules", "Die Module zusammenführen")

  /** Layer 4: a program's modules, each language's modules read by its frontend (cached per module texts), with what
    * their meta information holds ([[withMeta]]), merged into one neutral program, the languages in the order they first
    * appear. A module of a kind no frontend reads fails. Only [[rawToBe]] reads it, which keeps its result.
    */
  private val rawToNeutral: SyncPipeline[RawProgram, NeutralRead] = new SyncPipeline[RawProgram, NeutralRead] {
    override val steps: Vector[PipelineStepInfo] = readings.flatMap(_._2.steps) :+ mergeInfo

    override def apply(raw: RawProgram): PipelineResult[NeutralRead] = {
      val groups = raw.modules.groupBy(module => readings.indexWhere(_._1.kinds(module.format.kind)))
      groups.get(-1) match {
        case Some(unread) => PipelineResult.Failed(mergeInfo, PipelineDiagnostic(PipelineMessage(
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
  }

  /** Layer 5: a program read and merged ([[rawToNeutral]]), passed through the language-independent reading
    * ([[neutralReading]], each part, as it rewrites node by node) and bound with the program's dependencies ([[bind]]).
    * The result lists the patterns reading applied and the libraries the program calls
    * ([[ReadProgram.calledLibraries]]); kept per program.
    */
  val rawToBe: SyncPipeline[RawProgram, ReadProgram] = {
    val reading = neutralReading
    val independent = new SyncPipeline[NeutralRead, NeutralRead] {
      override val steps: Vector[PipelineStepInfo] = reading.steps
      override def apply(read: NeutralRead): PipelineResult[NeutralRead] =
        read.parts.foldLeft[PipelineResult[NeutralRead]](PipelineResult.Succeeded(read.copy(parts = Vector.empty))) { case (done, (language, part)) =>
          Pipeline.continue(done)(sofar => Pipeline.continue(reading(part))(program =>
            PipelineResult.Succeeded(sofar.copy(parts = sofar.parts :+ (language -> program)))))
        }
    }
    val binding = rawToNeutral.andThen(independent).andThen(bind)
    new SyncPipeline[RawProgram, ReadProgram] {
      override val steps: Vector[PipelineStepInfo] = binding.steps
      override def apply(raw: RawProgram): PipelineResult[ReadProgram] = binding(raw) match {
        case PipelineResult.Succeeded(read, warnings) => PipelineResult.Succeeded(read.copy(appliedPatterns = AppliedPattern.from(warnings)), warnings)
        case failed: PipelineResult.Failed => failed
      }
    }.cached(Some(32))
  }

  private[conversion] val textInfo = PipelineStepInfo("text-modules", PipelineLayer.Raw, "Take the text modules", "Die Textmodule nehmen")

  /** The modules of a program in one text language, or why it is not one. */
  private[conversion] def textModules(raw: RawProgram): StepResult[(TextFrontend, Vector[RawModule])] =
    Vector[TextFrontend](JavaFrontend, PythonFrontend).find(frontend => raw.modules.nonEmpty && raw.modules.forall(module => frontend.kinds(module.format.kind)))
      .fold(StepResult.Failed(PipelineDiagnostic(PipelineMessage("Only programs of Java or Python modules of one language have a text layer.",
        "Nur Programme aus Java- oder Python-Modulen einer Sprache haben eine Textebene.")))) (frontend => StepResult.Succeeded(frontend -> raw.modules))

  /** Layer 1: a program of one text language as written, its frontend's parse step (each module's tree is cached by
    * its text), so states and the routes after it ([[TextReading.fromParsed]]) share the trees.
    */
  val parse: SyncPipeline[RawProgram, ParsedProgram] = new SyncPipeline[RawProgram, ParsedProgram] {
    override val steps: Vector[PipelineStepInfo] = textInfo +: (JavaFrontend.parse.steps ++ PythonFrontend.parse.steps)
    override def apply(raw: RawProgram): PipelineResult[ParsedProgram] =
      Pipeline.continue(PipelineResult.of(textInfo, textModules(raw))) {
        case (JavaFrontend, modules) => JavaFrontend.parse(modules).map(ParsedProgram.Java(_))
        case (_, modules) => PythonFrontend.parse(modules).map(ParsedProgram.Python(_))
      }
  }

  /** A program of one text language as its layout-free Normalized program ([[TextReading.comparable]]). */
  val rawComparable: SyncPipeline[RawProgram, LayoutFreeProgram] = new SyncPipeline[RawProgram, LayoutFreeProgram] {
    override val steps: Vector[PipelineStepInfo] = textInfo +: java.comparable.steps
    override def apply(raw: RawProgram): PipelineResult[LayoutFreeProgram] =
      Pipeline.continue(PipelineResult.of(textInfo, textModules(raw))) {
        case (JavaFrontend, modules) => java.comparable(modules)
        case (_, modules) => python.comparable(modules)
      }
  }

  /** `program`, depending on `dependencies`, bound by `language`'s binder, with where its bound parts come from, its
    * source functions and the libraries it calls without depending on them.
    */
  private def bound(language: ProgrammingLanguage, dependencies: Set[BeDependency], program: NeutralProgram)
      : (it.evadid.vm.code.abstractions.BeExpression, Map[it.evadid.vm.conversion.layer.SourceIdentity[it.evadid.vm.code.abstractions.BeExpression], it.evadid.vm.conversion.layer.SourceSpan],
        Map[it.evadid.vm.conversion.layer.SourceSpan, it.evadid.vm.code.defining.BeDefineFunction], Set[BeDependency]) =
    language match {
      case AppLanguage.Java =>
        val (state, result) = JavaToExpression.convert(program, dependencies)
        (state.expression, result.sourceOrigins, result.sourceFunctions, result.missingLibraries)
      case AppLanguage.Python =>
        val (bound, details) = PythonToExpression.convert(program, dependencies)
        (bound.fullProgram, details.sourceOrigins, details.sourceFunctions, details.missingLibraries)
      case _ =>
        val built = ParsedProgramBuilder(language).build(program, dependencies)
        (BeStartProgram(built.expression), built.sourceOrigins, built.sourceFunctions, built.missingLibraries)
    }

}
