package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.naming.SourceNames
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.BeProgram
import it.evadid.vm.conversion.ExecutionRecording
import it.evadid.vm.conversion.project.SourceKind
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.{PipelineLayer, PipelineStepInfo, StepResult}
import it.evadid.vm.conversion.writing.{LanguageWriter, PartRole, WritingPattern, WrittenPart, WrittenProgram}
import it.evadid.vm.state.ProgrammingStateBeExpression

/** Python modules ([[BeToPython.program]]): one part per class and the module code, whose startup runs in
  * `def main()` (reported, [[PythonWritingPatterns.StatementsInMain]]), as global code. A module of classes alone starts with the module code's imports. What Python cannot
  * show (overloads, package-private members, a class's visibility) its patterns change and report
  * ([[PythonWritingPatterns]]).
  */
private[conversion] object PythonWriter extends PythonModuleWriter(None, PipelineStepInfo("be-to-python", PipelineLayer.Writing))

/** Python modules as [[PythonWriter]] writes them, as the step `stepInfo`; with `recorded`, as execution Python, whose turtle calls go to that
  * recording stub module ([[it.evadid.vm.conversion.ExecutionRecording]]), each reported as the pattern
  * `execution-recording`.
  */
private[conversion] class PythonModuleWriter(recorded: Option[String], override val stepInfo: PipelineStepInfo) extends LanguageWriter {
  override val kind: SourceKind = SourceKind.PythonModule
  override val splittable: Boolean = true

  override private[conversion] val patterns: Vector[WritingPattern] = PythonWritingPatterns.all

  /** Apart, the unused code is the module `unused_code` of the functions, as the module code would hold them. */
  override protected def writePrepared(program: ProgrammingStateBeExpression, humanLanguage: HumanLanguage, unusedCodeApart: Boolean): StepResult[WrittenProgram] = {
    val (classes, script, classesAt, unused) = BeToPython.program(program.expression, humanLanguage, unusedCodeApart, recorded)
    val unusedName = BeProgram.unusedCodeName(1).universalInterpretation()
    StepResult.Succeeded(WrittenProgram(kind, PythonModuleText.splitImports(script)._1,
      (classes :+ WrittenPart(PartRole.GlobalCode, BeEntityName.fromCodeString(SourceNames.entryFunction), SourceNames.entryFunction, script)) ++
        unused.map(WrittenPart(PartRole.UnusedCode, BeEntityName.fromCodeString(unusedName), unusedName, _)), classesAt),
      PythonWritingPatterns.StatementsInMain.messageFor(program.expression, humanLanguage).map(PythonWritingPatterns.StatementsInMain.applied).toVector ++
        PythonWritingPatterns.NamesKeptApart.messages(program.expression, PythonNames(humanLanguage).styled) ++
        recorded.toVector.flatMap(_ => ExecutionRecording.recordedCalls(program.expression)))
  }

  /** With the module code, its text with the classes where the writer placed them ([[WrittenProgram.classesAt]]);
    * without it, the program's imports, then the classes. The unused code comes last. Parts are joined by a blank line.
    */
  override def module(written: WrittenProgram, parts: Vector[WrittenPart]): String = {
    val classes = parts.filter(_.role.isInstanceOf[PartRole.ClassDefinition])
    val unused = parts.filter(_.role == PartRole.UnusedCode).map(_.text)
    val pieces = parts.find(_.role == PartRole.GlobalCode).fold(written.imports.filter(_ => classes.nonEmpty || unused.nonEmpty).toVector ++
      classes.map(_.text)) { global =>
      val at = classes.map(part => written.classesAt.getOrElse(part.spelled, 0)).distinct.sorted
      val cuts = (0 +: at :+ global.text.length).distinct
      cuts.zip(cuts.drop(1)).flatMap { (start, end) =>
        classes.filter(part => written.classesAt.getOrElse(part.spelled, 0) == start).map(_.text) :+ global.text.substring(start, end)
      } ++ classes.filter(part => written.classesAt.getOrElse(part.spelled, 0) == global.text.length).map(_.text)
    }
    (pieces ++ unused).map(_.trim).filter(_.nonEmpty).mkString("\n\n")
  }
}
