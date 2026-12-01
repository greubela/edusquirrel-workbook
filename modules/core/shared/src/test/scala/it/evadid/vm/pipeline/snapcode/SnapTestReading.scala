package it.evadid.vm.pipeline.snapcode

import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel
import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.pipeline.ControllerPipelines

/** Snap's reading route for tests of the lowering: blocks without a shared form are not rejected up front, so the
  * lowering reports them itself.
  */
object SnapTestReading {
  def read(xml: String): ControllerPipelines.SnapRead = read(SourceParsing.parse(xml, SourceLanguage.Snap).project.toTry.get)

  def read(project: TurtleStitchProgramModel.Project): ControllerPipelines.SnapRead =
    ControllerPipelines.outcome(ControllerPipelines.snapLowering.andThen(ControllerPipelines.snapFromNeutral(ProgrammingEnvironment.all))(project)).toTry.get
}
