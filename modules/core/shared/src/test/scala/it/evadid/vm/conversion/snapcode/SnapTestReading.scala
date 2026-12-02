package it.evadid.vm.conversion.snapcode

import it.evadid.vm.conversion.dependencies.ProgrammingEnvironment
import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchProgramModel
import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.conversion.Pipelines

/** Native projects use all frontend phases, just as XML input does. */
object SnapTestReading {
  def read(xml: String): Pipelines.SnapRead = read(SourceParsing.parse(xml, SourceLanguage.Snap).project.toTry.get)

  def read(project: TurtleStitchProgramModel.Project): Pipelines.SnapRead =
    Pipelines.snapFromProject(ProgrammingEnvironment.all)(project).toEither.toTry.get
}
