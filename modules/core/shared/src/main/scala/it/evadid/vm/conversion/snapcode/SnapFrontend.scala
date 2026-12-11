package it.evadid.vm.conversion.snapcode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.layer.{AppliedPattern, LayerPatterns, Pipeline, PipelineLayer, PipelineMessage, PipelineResult, PipelineStepInfo,
  StepResult, SyncPipeline}
import it.evadid.vm.conversion.SourceSteps
import it.evadid.vm.conversion.layer.PipelineSteps.{pattern, step}
import it.evadid.vm.conversion.intrinsics.ReadIntrinsicCalls
import it.evadid.vm.conversion.layer.LanguageFrontend
import it.evadid.vm.conversion.layer.Phase.{Adjusted, Normalized, Parsed}
import it.evadid.vm.conversion.neutral.NeutralProgram
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.conversion.project.{TextBasedProgramModule, SourceKind}
import it.evadid.workbook.interactions.programming.state.{ProgrammingStateSnapStructured, SnapStateMetaInformation}
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel

/** Snap's reading up to the language-independent layer ([[it.evadid.vm.conversion.layer.LanguageFrontend]]): a document
  * with its meta information ([[parse]], the one way into the Parsed layer), which a program's Snap module is read to
  * first ([[readXml]], [[fromModules]]). The native blocks are the same at every layer ([[SnapProgram]]).
  *
  *  - Normalized: [[NormalizeSnap]], then the variable getter's one spelling ([[SnapPatterns.VariableGetter]]).
  *  - Adjusted: the writer's helper definitions dropped ([[SnapPatterns.IntrinsicHelperDefinitions]]), say and think
  *    without a duration ([[SnapPatterns.TimedSpeech]]), comparisons of more than two values as pairs
  *    ([[SnapPatterns.ComparisonChain]]), then [[AdjustSnapUnsupported]].
  *  - Lowered: [[SnapToNeutral]] with its type constraints checked, several green-flag scripts reported as one program
  *    ([[SnapPatterns.greenFlagScriptsInOrder]]), then Snap's spellings of built-ins ([[ReadIntrinsicCalls]]).
  */
private[vm] object SnapFrontend extends LanguageFrontend {
  type Input = (SnapScalaModel.Document, SnapStateMetaInformation)
  type Layer[P] = SnapProgram[P]
  type Lowered = NeutralProgram

  override val language: ProgrammingLanguage = AppLanguage.SnapLanguage

  /** A Snap project is one module: the whole program. */
  override val kinds: Set[SourceKind] = Set(SourceKind.SnapProject)

  /** Native Snap syntax is retained even when its blocks have no shared form. */
  override val parse: SyncPipeline[Input, SnapProgram[Parsed]] =
    step("snap-syntax", PipelineLayer.Parsed, "Read Snap", "Snap lesen")((document, meta) => SnapProgram.fromDocument(document, meta))

  /** Snap XML read to its project state: the document and the meta information its scene header holds, depending on
    * `dependencies` too ([[ProgrammingStateSnapStructured.fromRaw]], converter 1); unreadable XML fails. A Snap state's
    * text ([[it.evadid.vm.conversion.ProgrammingStateConverter.readState]]) and a program's Snap module ([[fromModules]])
    * are read by it.
    */
  def readXml(dependencies: Set[BeDependency]): SyncPipeline[String, ProgrammingStateSnapStructured] = new SyncPipeline[String, ProgrammingStateSnapStructured] {
    private val reading = step("snap-state", PipelineLayer.Parsed, "Read the Snap project", "Das Snap-Projekt lesen")(
      ProgrammingStateSnapStructured.fromRaw(_, dependencies))
    /** The XML steps [[SourceParsing]] runs for it, then the project. */
    override val steps: Vector[PipelineStepInfo] = SourceSteps.snapStructure.steps ++ SourceSteps.snapDocument.steps ++ reading.steps
    override def apply(xml: String): PipelineResult[ProgrammingStateSnapStructured] = reading(xml)
  }

  /** The Parsed layer of a program's one Snap module: its project XML read with the meta information its scene header
    * holds ([[readXml]]), then [[parse]].
    */
  val fromModules: SyncPipeline[Vector[TextBasedProgramModule], SnapProgram[Parsed]] =
    step[Vector[TextBasedProgramModule], String]("snap-module", PipelineLayer.Raw, "Take the Snap project's module", "Das Modul des Snap-Projekts nehmen") {
      case Vector(module) => module.text
      case modules => throw ProgrammingConversionException.unsupported(s"A Snap program is one project; this one has ${modules.size} Snap modules.")
    }.andThen(readXml(Set.empty)).andThen(parse.adaptedFrom((state: ProgrammingStateSnapStructured) => state.model -> state.metaInformation))

  override val normalize: SyncPipeline[SnapProgram[Parsed], SnapProgram[Normalized]] =
    step("snap-normalize", PipelineLayer.Normalized, "Normalize Snap", "Snap normalisieren")(NormalizeSnap(_))
      .andThen(pattern(PipelineLayer.Normalized)(SnapPatterns.VariableGetter))

  val adjust: SyncPipeline[SnapProgram[Normalized], SnapProgram[Adjusted]] =
    pattern(PipelineLayer.Adjusted)(SnapPatterns.IntrinsicHelperDefinitions)
      .andThen(pattern(PipelineLayer.Adjusted)(SnapPatterns.TimedSpeech))
      .andThen(pattern(PipelineLayer.Adjusted)(SnapPatterns.ComparisonChain))
      .andThen(Pipeline.syncFromFunction(PipelineStepInfo("snap-adjust-unsupported", PipelineLayer.Adjusted, "Check Snap support",
        "Snap-Unterstützung prüfen"))(AdjustSnapUnsupported(_)))

  private val intrinsics = ReadIntrinsicCalls(AppLanguage.SnapLanguage)

  override val patterns: Vector[LayerPatterns] = Vector(
    LayerPatterns(PipelineLayer.Normalized, Vector(SnapPatterns.VariableGetter.info)),
    LayerPatterns(PipelineLayer.Adjusted, Vector(SnapPatterns.IntrinsicHelperDefinitions.info, SnapPatterns.TimedSpeech.info,
      SnapPatterns.ComparisonChain.info, SnapPatterns.unsupportedBlock)),
    LayerPatterns(PipelineLayer.LanguageIndependent, Vector(SnapPatterns.greenFlagScriptsInOrder, intrinsics.info)))

  /** Lowering, then the lowered project's local type constraints are checked; Snap's canvas layout has no shared form
    * and stays with its project.
    */
  val lower: SyncPipeline[SnapProgram[Adjusted], NeutralProgram] =
    Pipeline.syncFromFunction(PipelineStepInfo("snap-lowering", PipelineLayer.LanguageIndependent, "Translate Snap to the shared form",
      "Snap in die gemeinsame Form übersetzen")) { (program: SnapProgram[Adjusted]) =>
      val lowered = SnapToNeutral(program)
      lowered.typeConstraints.foreach(_.validate())
      val greenFlagScripts = lowered.canvasLayout.scripts.count(_.hasReceiveGo)
      StepResult.Succeeded(lowered.program, Option.when(greenFlagScripts > 1)(AppliedPattern.unlocated(SnapPatterns.greenFlagScriptsInOrder,
        PipelineMessage(s"The $greenFlagScripts green-flag scripts run one after another, in the project's order; Snap runs them at the same time.",
          s"Die $greenFlagScripts Grüne-Flagge-Skripte laufen nacheinander, in der Reihenfolge des Projekts; Snap führt sie gleichzeitig aus."))).toVector)
    }.andThen(pattern(PipelineLayer.LanguageIndependent)(intrinsics))
}
