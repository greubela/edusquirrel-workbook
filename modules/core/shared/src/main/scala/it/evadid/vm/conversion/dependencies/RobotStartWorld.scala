package it.evadid.vm.conversion.dependencies

import it.evadid.core.util.io.JsonText
import it.evadid.vm.code.defining.LibraryFile
import it.evadid.vm.code.defining.LibraryFile.Origin
import it.evadid.vm.execution.ModuleInputs
import it.evadid.vm.modules.RobotFunctionality

/** The file of the robot library that holds the world the robot starts in, as Robot Karol's JSON between triple
  * quotes: an empty world as the library has it, the world of a program's inputs in its download ([[startingIn]]).
  */
private[conversion] object RobotStartWorld {
  val python: LibraryFile = LibraryFile("robot_worlds", LibraryTexts.Python.robot_worlds, Origin.Delivered)
  val java: LibraryFile = LibraryFile("RobotWorlds", LibraryTexts.Java.RobotWorlds, Origin.Delivered)

  private val quotes = "\"\"\""

  /** `file` as a program reading `inputs` takes it along: the start world's file with the robot's world, if it has one; any
    * other file as it is.
    */
  def startingIn(file: LibraryFile, inputs: ModuleInputs): LibraryFile =
    inputs.world(RobotFunctionality.moduleName).filter(_ => file == python || file == java).fold(file) { world =>
      val (start, end) = (file.text.indexOf('{', file.text.indexOf(quotes)), file.text.lastIndexOf('}', file.text.lastIndexOf(quotes)) + 1)
      file.copy(text = file.text.substring(0, start) + JsonText.write(world) + file.text.substring(end))
    }
}
