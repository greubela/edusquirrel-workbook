package it.evadid.vm.projectexport

import it.evadid.core.util.InfoUtil

import it.evadid.core.datastructures.language.AppLanguage.{EvaLanguage, Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.workbook.interactions.programming.state.ProgrammingState

import scala.util.control.NonFatal

/**
 * Downloadable projects for the programming editors, one format per language: a BlueJ project for Java,
 * a folder with `main.py` for Python, the project XML for Snap and the expression state as JSON for Eva. Programs
 * in another language are converted first, so the result follows the editor tab the student downloads from.
 * File endings are the languages' [[ProgrammingLanguage.fileEnding]].
 */
object ProjectExport {
  def forLanguage(state: ProgrammingState, language: ProgrammingLanguage, title: String): Either[String, ExportedProject] = language match {
    case Java => JavaProjectExport.blueJ(state, title)
    case Python => python(state, title)
    case SnapLanguage => attempt(singleFile(title, SnapLanguage, state.toSnapXml))
    case EvaLanguage => attempt(singleFile(title, EvaLanguage, ProgrammingState.serializer.serialize(state.toBeExpression)))
    case other => Left(s"Downloading $other projects is not supported.")
  }

  /** `main.py`; the printer already adds imports such as `turtle` and the definitions of libraries. */
  def python(state: ProgrammingState, title: String): Either[String, ExportedProject] = attempt {
    val main = state.toPythonCode.trim + "\n"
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
