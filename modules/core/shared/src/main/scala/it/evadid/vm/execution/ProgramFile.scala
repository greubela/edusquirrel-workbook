package it.evadid.vm.execution

import upickle.default.ReadWriter

/** A file of the Python a run executes in Pyodide ([[RunnableProgram.python]]): `name`, as tracebacks, steps and the
  * places of calls name it ([[ProgramLine]]), and the `text` that runs. A file of Python as written is named as its module
  * is ([[it.evadid.vm.conversion.project.ModuleId.name]], e.g. `Circle.py`); the Python a converted program prints is
  * one file named [[it.evadid.vm.execution.python.PythonRuntime.programFile]]. The other files import it by `module`
  * ([[it.evadid.vm.conversion.project.ModuleId.importedAs]]), none for a file without a path.
  */
final case class ProgramFile(name: String, text: String, module: Option[String] = None) derives ReadWriter

/** A line of a program: the `file` it is in, named as its module is ([[ProgramFile.name]]), and its number from 1. A
  * marked Snap project counts as one file, [[ProgramLine.snapProject]], whose lines are its blocks' numbers
  * ([[it.evadid.vm.state.snap.SnapBlockMarks]]).
  */
final case class ProgramLine(file: String, line: Int) derives ReadWriter

object ProgramLine {
  /** The file a marked Snap project's blocks are the lines of. */
  val snapProject = "<snap-project>"
}
