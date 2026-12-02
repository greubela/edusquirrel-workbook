package it.evadid.vm.conversion.snapcode

import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.layer.Phase.Parsed
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel
import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.conversion.Pipelines
import it.evadid.workbook.interactions.programming.state.snap.SnapCanvasLayout

/** Native projects use all frontend phases, just as XML input does. The canvas layout has no shared form: it is the
  * lowering's ([[SnapToNeutral]]).
  */
object SnapTestReading {
  final case class Read(expression: BeStartProgram, canvasLayout: SnapCanvasLayout)

  def read(xml: String): Read = read(SourceParsing.parse(xml, SourceLanguage.Snap).project.toTry.get)

  def read(project: TurtleStitchProgramModel.Project): Read =
    Read(Pipelines.snapToBe(ProgrammingEnvironment.all)(SnapProgram.fromProject(project)).orThrow, lowered(SnapProgram.fromProject(project)).canvasLayout)

  /** The lowering of `program`: the frontend's neutral program, with the canvas layout of its scripts. */
  def lowered(program: SnapProgram[Parsed]): SnapToNeutral.Lowered = {
    val adjusted = SnapFrontend.normalize.andThen(SnapFrontend.adjust)(program).orThrow
    SnapToNeutral(adjusted).copy(program = SnapFrontend.lower(adjusted).orThrow)
  }
}
