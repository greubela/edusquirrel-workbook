package it.evadid.vm.conversion.dependencies

import it.evadid.core.util.io.JsonText
import it.evadid.vm.code.defining.LibraryFile
import it.evadid.vm.execution.ModuleInputs
import it.evadid.vm.modules.RobotFunctionality

/** The world the robot starts in outside the workbook: the robot library's files hold it as Robot Karol's JSON between
  * triple quotes, their first such text starting with a brace. It is an empty world there, and the world of a program's inputs in
  * its download ([[startingIn]]).
  */
private[conversion] object RobotStartWorld {
  private val world = "(?s)(\"\"\"\\s*)\\{.*?\\}(\\s*\"\"\")".r

  /** `file` as a program reading `inputs` takes it along: a file of the robot library with the robot's world, if the inputs
    * have one; any other file as it is.
    */
  def startingIn(file: LibraryFile, inputs: ModuleInputs): LibraryFile =
    inputs.world(RobotFunctionality.moduleName).filter(_ => LibraryFilesUsed.libraryOf(file).contains(KnownDependencies.robot)).fold(file)(start =>
      file.copy(text = world.replaceFirstIn(file.text, "$1" + JsonText.write(start) + "$2")))
}
