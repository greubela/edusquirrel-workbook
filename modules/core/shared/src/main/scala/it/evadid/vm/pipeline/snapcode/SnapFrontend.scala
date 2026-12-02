package it.evadid.vm.pipeline.snapcode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel
import it.evadid.vm.pipeline.{Pipeline, PipelineResult, PipelineStepInfo, SyncPipeline}
import it.evadid.vm.pipeline.PipelineSteps.{pattern, step}
import it.evadid.vm.pipeline.intrinsics.ReadIntrinsicCalls
import it.evadid.vm.pipeline.layer.LanguageFrontend
import it.evadid.vm.pipeline.layer.Phase.{Adjusted, Normalized, Parsed}
import it.evadid.vm.pipeline.neutral.NeutralProgram
import it.evadid.workbook.interactions.programming.state.SnapStateMetaInformation
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel

/** Snap's reading up to the language-independent layer ([[it.evadid.vm.pipeline.layer.LanguageFrontend]]): a document
  * with its meta information, or an already read project ([[fromProject]]). The native blocks are the same at every
  * layer ([[SnapProgram]]); the lowered program keeps the canvas layout of its scripts.
  *
  *  - Normalized: [[NormalizeSnap]].
  *  - Adjusted: [[AdjustSnapUnsupported]].
  *  - Lowered: [[SnapToNeutral]], then Snap's spellings of built-ins ([[ReadIntrinsicCalls]]).
  */
object SnapFrontend extends LanguageFrontend {
  type Input = (SnapScalaModel.Document, SnapStateMetaInformation)
  type Layer[P] = SnapProgram[P]
  type Lowered = SnapToNeutral.Lowered

  override val language: ProgrammingLanguage = AppLanguage.SnapLanguage

  /** Native Snap syntax is retained even when its blocks have no shared form. */
  override val parse: SyncPipeline[Input, SnapProgram[Parsed]] =
    step("snap-syntax", "Read Snap", "Snap lesen")((document, meta) => SnapProgram.fromDocument(document, meta))

  /** The same layer from an already read project. */
  val fromProject: SyncPipeline[TurtleStitchProgramModel.Project, SnapProgram[Parsed]] =
    step("snap-syntax", "Read Snap", "Snap lesen")(SnapProgram.fromProject(_))

  override val normalize: SyncPipeline[SnapProgram[Parsed], SnapProgram[Normalized]] =
    step("snap-normalize", "Normalize Snap", "Snap normalisieren")(NormalizeSnap(_))

  override val adjust: SyncPipeline[SnapProgram[Normalized], SnapProgram[Adjusted]] =
    step("snap-adjust-unsupported", "Check Snap support", "Snap-Unterstützung prüfen")(AdjustSnapUnsupported(_))

  override val lower: SyncPipeline[SnapProgram[Adjusted], SnapToNeutral.Lowered] =
    step("snap-lowering", "Translate Snap to the shared form", "Snap in die gemeinsame Form übersetzen")(SnapToNeutral(_))
      .andThen(onProgram(pattern(ReadIntrinsicCalls(AppLanguage.SnapLanguage))))

  /** `reading` on the neutral program of a lowered Snap program, keeping its canvas layout. */
  def onProgram(reading: SyncPipeline[NeutralProgram, NeutralProgram]): SyncPipeline[SnapToNeutral.Lowered, SnapToNeutral.Lowered] =
    new SyncPipeline[SnapToNeutral.Lowered, SnapToNeutral.Lowered] {
      override val steps: Vector[PipelineStepInfo] = reading.steps
      override def apply(input: SnapToNeutral.Lowered): PipelineResult[SnapToNeutral.Lowered] =
        Pipeline.continue(reading(input.program))(program => PipelineResult.Succeeded(input.copy(program = program)))
    }
}
