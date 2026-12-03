package it.evadid.vm.conversion.snapcode

import it.evadid.vm.conversion.turtlestitchexpression.{TurtleStitchModelMapper, TurtleStitchProgramModel}
import it.evadid.vm.conversion.layer.Phase.{Parsed, Normalized, Adjusted}
import it.evadid.workbook.interactions.programming.state.SnapStateMetaInformation
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel

/** Snap uses the same native node family at every phase; the container fixes the frontend's order. */
final class SnapProgram[P] private[snapcode](val project: TurtleStitchProgramModel.Project, val document: Option[SnapScalaModel.Document])

object SnapProgram {
  private[snapcode] def apply[P](project: TurtleStitchProgramModel.Project, document: Option[SnapScalaModel.Document]): SnapProgram[P] =
    new SnapProgram(project, document)
  def fromProject(project: TurtleStitchProgramModel.Project, document: Option[SnapScalaModel.Document] = None): SnapProgram[Parsed] = SnapProgram(project, document)
  def fromDocument(document: SnapScalaModel.Document, meta: SnapStateMetaInformation): SnapProgram[Parsed] =
    SnapProgram(TurtleStitchModelMapper.toProject(document).copy(meta = meta), Some(document))
}

/** Native blocks are already Snap's canonical syntax. Writer planning is not a reading normalization. */
private[vm] object NormalizeSnap {
  def apply(input: SnapProgram[Parsed]): SnapProgram[Normalized] = SnapProgram(input.project, input.document)
}

/** Support is decided here, while Parsed and Normalized retain the complete native project. */
private[vm] object AdjustSnapUnsupported {
  def apply(input: SnapProgram[Normalized]): SnapProgram[Adjusted] = {
    SnapUnsupported.validate(input.project, input.document)
    SnapProgram(SnapUnsupported.withoutIntrinsicHelpers(input.project), input.document)
  }
}
