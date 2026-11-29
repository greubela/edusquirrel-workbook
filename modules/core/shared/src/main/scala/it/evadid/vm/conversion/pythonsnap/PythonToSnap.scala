package it.evadid.vm.conversion.pythonsnap

import it.evadid.vm.parsing.source.SourceParsing
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage

import it.evadid.workbook.interactions.programming.state.ProgrammingStateSnapScalaModel
import it.evadid.workbook.interactions.programming.state.snap.SnapCanvasLayout

import it.evadid.vm.conversion.expressionsnap.ExpressionToSnap

import it.evadid.core.datastructures.language.AppLanguage.Python

import it.evadid.vm.conversion.snapexpression.SnapExpressionSupport.*

object PythonToSnap {
  /** Apply Python to the project XML `currentXml`, retaining its layout and authored block definitions. */
  def replacing(currentXml: String, source: String): Either[String, String] =
    applyPython(source, it.evadid.vm.conversion.snappython.SnapProgramDerivation.fromXml(currentXml).canvasLayout, currentXml)

  /**
   * Parse Python, validate the turtle subset, and write Snap project XML.
   * @param previousLayout derived script partitions from the current XML, if known
   * @param previousXml the XML being replaced; its custom block definitions are merged
   *                    forward so labels, slot types and categories survive
   */
  def applyPython(
      source: String,
      previousLayout: SnapCanvasLayout = SnapCanvasLayout.empty,
      previousXml: String = ""
  ): Either[String, String] =
    try
      val program = SourceParsing.parse(source, SourceLanguage.Python).parsed().program
      validateSubset(program.fullProgram) match
        case Left(message) => Left(message)
        case Right(statements) =>
          if statements.isEmpty && collectUserFunctionArities(program.fullProgram).isEmpty then
            Right(ProgrammingStateSnapScalaModel.empty.toSnapXml)
          else
            val layout = reconcileLayout(previousLayout, scriptStatementCount(statements))
            Right(ExpressionToSnap.fromProgram(program, layout, previousXml))
    catch
      case e: Throwable =>
        val detail = Option(e.getMessage).filter(_.nonEmpty).getOrElse(e.getClass.getSimpleName)
        Left(s"Parse error; keeping existing blocks. ($detail)")

}
