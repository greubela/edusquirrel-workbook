package it.evadid.vm.conversion.snapcode

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.snapexpression.SnapMetaHeader
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel
import it.evadid.vm.conversion.Pipelines
import it.evadid.workbook.interactions.programming.state.SnapStateMetaInformation
import it.evadid.workbook.interactions.programming.state.snap.SnapCanvasLayout
import it.evadid.vm.conversion.dependencies.KnownDependencies

/** Native projects use all frontend phases, just as XML input does, read as programs depending on every library an
  * exercise can give. The canvas layout has no shared form: it is the lowering's ([[SnapToNeutral]]).
  */
object SnapTestReading {
  final case class Read(expression: BeExpression, canvasLayout: SnapCanvasLayout)

  /** `xml` read with the meta information its scene header holds. */
  def read(xml: String): Read = {
    val source = SourceParsing.snap(xml)
    read(source.project.toTry.get, source.syntax.toOption.flatMap(SnapMetaHeader.of).getOrElse(SnapStateMetaInformation(Set.empty)))
  }

  def read(project: TurtleStitchProgramModel.Project, meta: SnapStateMetaInformation = SnapStateMetaInformation(Set.empty)): Read = {
    val program = SnapProgram.fromProject(project, meta.copy(availableDependencies =
      meta.availableDependencies ++ KnownDependencies.libraries))
    Read(Pipelines.snapToBe(program).orThrow.program.expression, lowered(program).canvasLayout)
  }

  /** The lowering of `program`: the frontend's neutral program, with the canvas layout of its scripts. */
  def lowered(program: SnapProgram[Parsed]): SnapToNeutral.Lowered = {
    val adjusted = SnapFrontend.normalize.andThen(SnapFrontend.adjust)(program).orThrow
    SnapToNeutral(adjusted).copy(program = SnapFrontend.lower(adjusted).orThrow)
  }
}
