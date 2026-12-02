package it.evadid.vm.conversion.snapcode

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.layer.SyncPipeline
import it.evadid.vm.conversion.layer.PipelineSteps.{pattern, step}
import it.evadid.vm.conversion.intrinsics.ReadIntrinsicCalls
import it.evadid.vm.conversion.layer.LanguageFrontend
import it.evadid.vm.conversion.layer.Phase.{Adjusted, Normalized, Parsed}
import it.evadid.vm.conversion.neutral.NeutralProgram
import it.evadid.vm.code.errors.ProgrammingConversionException
import it.evadid.vm.conversion.project.{RawModule, SourceKind}
import it.evadid.workbook.interactions.programming.state.{ProgrammingStateSnapScalaModel, SnapStateMetaInformation}
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel

/** Snap's reading up to the language-independent layer ([[it.evadid.vm.conversion.layer.LanguageFrontend]]): a document
  * with its meta information, or a program's Snap module ([[fromModules]]). The native blocks are the same at every
  * layer ([[SnapProgram]]).
  *
  *  - Normalized: [[NormalizeSnap]].
  *  - Adjusted: [[AdjustSnapUnsupported]].
  *  - Lowered: [[SnapToNeutral]] with its type constraints checked, then Snap's spellings of built-ins ([[ReadIntrinsicCalls]]).
  */
object SnapFrontend extends LanguageFrontend {
  type Input = (SnapScalaModel.Document, SnapStateMetaInformation)
  type Layer[P] = SnapProgram[P]
  type Lowered = NeutralProgram

  override val language: ProgrammingLanguage = AppLanguage.SnapLanguage

  /** A Snap project is one module: the whole program. */
  override val kinds: Set[SourceKind] = Set(SourceKind.SnapProject)

  /** Native Snap syntax is retained even when its blocks have no shared form. */
  override val parse: SyncPipeline[Input, SnapProgram[Parsed]] =
    step("snap-syntax", "Read Snap", "Snap lesen")((document, meta) => SnapProgram.fromDocument(document, meta))

  /** The same layer from a program's one Snap module: its project XML, with the meta information its scene header
    * holds ([[ProgrammingStateSnapScalaModel.fromRaw]]).
    */
  val fromModules: SyncPipeline[Vector[RawModule], SnapProgram[Parsed]] = step("snap-syntax", "Read Snap", "Snap lesen") {
    case Vector(module) =>
      val state = ProgrammingStateSnapScalaModel.fromRaw(module.text)
      SnapProgram.fromDocument(state.model, state.metaInformation)
    case modules => throw ProgrammingConversionException.unsupported(s"A Snap program is one project; this one has ${modules.size} Snap modules.")
  }

  override val normalize: SyncPipeline[SnapProgram[Parsed], SnapProgram[Normalized]] =
    step("snap-normalize", "Normalize Snap", "Snap normalisieren")(NormalizeSnap(_))

  override val adjust: SyncPipeline[SnapProgram[Normalized], SnapProgram[Adjusted]] =
    step("snap-adjust-unsupported", "Check Snap support", "Snap-Unterstützung prüfen")(AdjustSnapUnsupported(_))

  /** Lowering, then the lowered project's local type constraints are checked; Snap's canvas layout has no shared form
    * and stays with its project.
    */
  override val lower: SyncPipeline[SnapProgram[Adjusted], NeutralProgram] =
    step("snap-lowering", "Translate Snap to the shared form", "Snap in die gemeinsame Form übersetzen") { (program: SnapProgram[Adjusted]) =>
      val lowered = SnapToNeutral(program)
      lowered.typeConstraints.foreach(_.validate())
      lowered.program
    }.andThen(pattern(ReadIntrinsicCalls(AppLanguage.SnapLanguage)))
}
