package it.evadid.vm.projectexport

import it.evadid.core.util.InfoUtil

import it.evadid.core.datastructures.language.AppLanguage.{EvaLanguage, Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.vm.modules.BeModules
import it.evadid.vm.simulation.data.{DataLibrarySources, DataWorld}
import it.evadid.workbook.interactions.programming.state.{ProgrammingState, ProgrammingStateRaw}

import scala.util.control.NonFatal

/**
 * Downloadable projects for the programming editors, one format per language: a BlueJ project for Java,
 * a folder with `main.py` for Python, the project XML for Snap and the expression state as JSON for Eva. Programs
 * in another language are converted first, so the result follows the editor tab the student downloads from.
 * File endings are the languages' [[ProgrammingLanguage.fileEnding]].
 */
object ProjectExport {
  def forLanguage(state: ProgrammingState, language: ProgrammingLanguage, title: String,
      world: DataWorld = DataWorld()): Either[String, ExportedProject] = language match {
    case Java => JavaProjectExport.blueJ(state, title, world)
    case Python => python(state, title, world)
    case SnapLanguage => attempt(singleFile(title, SnapLanguage, state.toSnapXml.code))
    case EvaLanguage => attempt(singleFile(title, EvaLanguage, ProgrammingState.serializer.serialize(state.toBeExpression)))
    case other => Left(s"Downloading $other projects is not supported.")
  }

  /** `main.py` with the list and sudoku classes it calls; the printer already adds imports such as `turtle`. */
  def python(state: ProgrammingState, title: String, world: DataWorld = DataWorld()): Either[String, ExportedProject] = attempt {
    val source = state match {
      case ProgrammingStateRaw(Python, code) => code
      case other => other.toPython.code
    }
    val program = try Some(state.toBeExpression.expression) catch { case NonFatal(_) => None }
    def uses(module: it.evadid.vm.modules.BeModule[?]) = program.exists(_.moduleCalls(module).nonEmpty)
    def defines(name: String) = source.linesIterator.exists(line => line.startsWith(s"class $name:") || line.startsWith(s"class $name("))
    val libraries = Seq(
      Option.when(uses(BeModules.NumberList) && !defines("NumberList"))(DataLibrarySources.pythonNumberList(world.list)),
      Option.when(uses(BeModules.Sudoku) && !defines("Sudoku"))(DataLibrarySources.pythonSudoku(world.sudoku))).flatten
    val main = (libraries :+ source.trim).mkString("", "\n\n", "\n")
    ExportedProject(InfoUtil.fileNameSafe(title), Seq(ProjectFile(s"main.${Python.fileEnding}", main)))
  }

  /** A project of one file named after the title, such as `title.xml`. */
  private def singleFile(title: String, language: ProgrammingLanguage, content: String): ExportedProject = {
    val name = InfoUtil.fileNameSafe(title)
    ExportedProject(name, Seq(ProjectFile(s"$name.${language.fileEnding}", content)))
  }

  private def attempt(project: => ExportedProject): Either[String, ExportedProject] =
    try Right(project) catch { case NonFatal(error) => Left(Option(error.getMessage).getOrElse(error.getClass.getSimpleName)) }
}
