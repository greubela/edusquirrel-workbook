package it.evadid.vm.pipeline.snapcode

import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel
import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.pipeline.ControllerPipelines

/** Native projects use all frontend phases, just as XML input does. */
object SnapTestReading {
  def read(xml: String): ControllerPipelines.SnapRead = read(SourceParsing.parse(xml, SourceLanguage.Snap).project.toTry.get)

  def read(project: TurtleStitchProgramModel.Project): ControllerPipelines.SnapRead =
    ControllerPipelines.outcome(ControllerPipelines.snapFromProject(ProgrammingEnvironment.all)(project)).toTry.get
}
