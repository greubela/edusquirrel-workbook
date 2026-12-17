package it.evadid.vm.conversion.snapcode

import it.evadid.vm.code.errors.{ProgrammingConversionError, ProgrammingConversionKind}
import it.evadid.vm.conversion.layer.{AppliedPattern, GenericAstElement, PipelineDiagnostic, PipelineMessage, StepResult}
import it.evadid.vm.conversion.turtlestitchexpression.{TurtleStitchModelMapper, TurtleStitchProgramModel}
import it.evadid.vm.conversion.layer.Phase.{Parsed, Normalized, Adjusted}
import it.evadid.workbook.interactions.programming.state.SnapStateMetaInformation
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel

/** Snap uses the same native node family at every phase; the container fixes the frontend's order. Its blocks have
  * no syntax-tree children: Snap's patterns read the project ([[SnapPatterns]]). The project is the program view of the
  * document, derived here only ([[SnapProgram.fromDocument]]); the meta information is the state's, kept beside it.
  */
private[vm] final class SnapProgram[P] private[snapcode](val project: TurtleStitchProgramModel.Project,
    val document: Option[SnapScalaModel.Document], val meta: SnapStateMetaInformation) extends GenericAstElement {
  override def children: Seq[GenericAstElement] = Nil

  /** This program at the next layer, its project changed to `changed` (by a pattern or step); document and meta stay. */
  private[snapcode] def withProject[Q](changed: TurtleStitchProgramModel.Project): SnapProgram[Q] = new SnapProgram(changed, document, meta)
}

private[vm] object SnapProgram {
  /** A mapped project at the Parsed layer, for the frontend's specs; programs enter it by [[SnapFrontend.parse]]. */
  private[snapcode] def fromProject(project: TurtleStitchProgramModel.Project, meta: SnapStateMetaInformation = SnapStateMetaInformation(Set.empty),
      document: Option[SnapScalaModel.Document] = None): SnapProgram[Parsed] = new SnapProgram(project, document, meta)

  /** [[SnapFrontend.parse]]: a document read with its meta information. */
  private[snapcode] def fromDocument(document: SnapScalaModel.Document, meta: SnapStateMetaInformation): SnapProgram[Parsed] =
    new SnapProgram(TurtleStitchModelMapper.toProject(document), Some(document), meta)
}

/** Native blocks are already Snap's canonical syntax; the normalizing patterns that follow ([[SnapPatterns]]) only unify
  * spellings. Writer planning is not a reading normalization.
  */
private[vm] object NormalizeSnap {
  def apply(input: SnapProgram[Parsed]): SnapProgram[Normalized] = input.withProject(input.project)
}

/** Support is decided here, while Parsed and Normalized retain the complete native project: a project with blocks
  * without a shared form ([[SnapUnsupported.selectors]]), or using known ones in a way without one
  * ([[SnapUnsupported.reasons]]), has none, as Snap's projects keep no unsupported parts. Each block or reason is
  * reported as [[SnapPatterns.unsupportedBlock]], and the step fails with all of them.
  */
private[vm] object AdjustSnapUnsupported {
  def apply(input: SnapProgram[Normalized]): StepResult[SnapProgram[Adjusted]] = {
    val blocks = SnapUnsupported.selectors(input.project, input.document).toVector
    val reasons = if blocks.isEmpty then SnapUnsupported.reasons(input.project, input.meta) else Vector.empty

    def notSupported(reason: String) = PipelineMessage(s"Not supported: $reason", s"Nicht unterstützt: $reason", s"Non pris en charge : $reason")

    val (failure, reported) =
      if blocks.nonEmpty then (PipelineMessage(s"Unsupported Snap blocks: ${blocks.mkString(", ")}",
        s"Nicht unterstützte Snap-Blöcke: ${blocks.mkString(", ")}", s"Blocs Snap non pris en charge : ${blocks.mkString(", ")}"),
        blocks.map(block => PipelineMessage(s"Unsupported Snap block: $block", s"Nicht unterstützter Snap-Block: $block", s"Bloc Snap non pris en charge : $block")))
      else (notSupported(reasons.mkString(" ")), reasons.map(notSupported))
    if reported.isEmpty then StepResult.Succeeded(input.withProject(input.project))
    else StepResult.Failed(PipelineDiagnostic(failure, conversion = Some(ProgrammingConversionError(ProgrammingConversionKind.UnsupportedConstruct))),
      reported.map(AppliedPattern.unlocated(SnapPatterns.unsupportedBlock, _)))
  }
}
