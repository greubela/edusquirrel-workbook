package it.evadid.vm.conversion.snapcode

import it.evadid.vm.code.errors.{ProgrammingConversionError, ProgrammingConversionKind}
import it.evadid.vm.conversion.layer.{AppliedPattern, GenericAstElement, PipelineDiagnostic, PipelineMessage, StepResult}
import it.evadid.vm.conversion.turtlestitchexpression.{TurtleStitchModelMapper, TurtleStitchProgramModel}
import it.evadid.vm.conversion.layer.Phase.{Parsed, Normalized, Adjusted}
import it.evadid.workbook.interactions.programming.state.SnapStateMetaInformation
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel

/** Snap uses the same native node family at every phase; the container fixes the frontend's order. Its blocks have
  * no syntax-tree children: Snap's patterns read the project ([[SnapPatterns]]).
  */
final class SnapProgram[P] private[snapcode](val project: TurtleStitchProgramModel.Project, val document: Option[SnapScalaModel.Document])
    extends GenericAstElement {
  override def children: Seq[GenericAstElement] = Nil
}

object SnapProgram {
  private[snapcode] def apply[P](project: TurtleStitchProgramModel.Project, document: Option[SnapScalaModel.Document]): SnapProgram[P] =
    new SnapProgram(project, document)
  /** A mapped project at the Parsed layer, for the frontend's specs; programs enter it by [[SnapFrontend.parse]]. */
  private[snapcode] def fromProject(project: TurtleStitchProgramModel.Project, document: Option[SnapScalaModel.Document] = None): SnapProgram[Parsed] =
    SnapProgram(project, document)
  /** [[SnapFrontend.parse]]: a document read with its meta information. */
  private[snapcode] def fromDocument(document: SnapScalaModel.Document, meta: SnapStateMetaInformation): SnapProgram[Parsed] =
    SnapProgram(TurtleStitchModelMapper.toProject(document).copy(meta = meta), Some(document))
}

/** Native blocks are already Snap's canonical syntax; the normalizing patterns that follow ([[SnapPatterns]]) only unify
  * spellings. Writer planning is not a reading normalization.
  */
private[vm] object NormalizeSnap {
  def apply(input: SnapProgram[Parsed]): SnapProgram[Normalized] = SnapProgram(input.project, input.document)
}

/** Support is decided here, while Parsed and Normalized retain the complete native project: a project with blocks
  * without a shared form ([[SnapUnsupported.selectors]]), or using known ones in a way without one
  * ([[SnapUnsupported.reasons]]), has none, as Snap's projects keep no unsupported parts. Each block or reason is
  * reported as [[SnapPatterns.unsupportedBlock]], and the step fails with all of them.
  */
private[vm] object AdjustSnapUnsupported {
  def apply(input: SnapProgram[Normalized]): StepResult[SnapProgram[Adjusted]] = {
    val blocks = SnapUnsupported.selectors(input.project, input.document).toVector
    val reasons = if blocks.isEmpty then SnapUnsupported.reasons(input.project) else Vector.empty
    def notSupported(reason: String) = PipelineMessage(s"Not supported: $reason", s"Nicht unterstützt: $reason")
    val (failure, reported) =
      if blocks.nonEmpty then (PipelineMessage(s"Unsupported Snap blocks: ${blocks.mkString(", ")}",
        s"Nicht unterstützte Snap-Blöcke: ${blocks.mkString(", ")}"),
        blocks.map(block => PipelineMessage(s"Unsupported Snap block: $block", s"Nicht unterstützter Snap-Block: $block")))
      else (notSupported(reasons.mkString(" ")), reasons.map(notSupported))
    if reported.isEmpty then StepResult.Succeeded(SnapProgram(input.project, input.document))
    else StepResult.Failed(PipelineDiagnostic(failure, conversion = Some(ProgrammingConversionError(ProgrammingConversionKind.UnsupportedConstruct))),
      reported.map(AppliedPattern.unlocated(SnapPatterns.unsupportedBlock, _)))
  }
}
