package it.evadid.vm.conversion.pythoncode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.project.{ModuleMeta, SourceKind}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.{PipelineLayer, PipelineStepInfo}
import it.evadid.vm.conversion.writing.{LanguageWriter, PartRole, WrittenPart, WrittenProgram}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression

/** Python modules ([[BeToPython.program]]): one part per class and the module code, whose startup runs in
  * `def main()`, as global code. A module of classes alone starts with the module code's imports. What Python cannot
  * show of the program's visibilities ([[unshownVisibilities]]) and the names it writes overloads under
  * ([[PythonOverloads]]) are the written program's meta information.
  */
private[conversion] object PythonWriter extends LanguageWriter {
  override val kind: SourceKind = SourceKind.PythonModule
  override val splittable: Boolean = true
  override val stepInfo: PipelineStepInfo = PipelineStepInfo("be-to-python", PipelineLayer.Writing, "Write Python", "Python schreiben")

  override def write(program: ProgrammingStateBeExpression, humanLanguage: HumanLanguage): WrittenProgram =
    written(program, humanLanguage, unusedCodeApart = false)

  /** The unused code is the module `unused_code` of the functions, as the module code would hold them. */
  override def writeWithUnusedCodeApart(program: ProgrammingStateBeExpression, humanLanguage: HumanLanguage): WrittenProgram =
    written(program, humanLanguage, unusedCodeApart = true)

  private def written(program: ProgrammingStateBeExpression, humanLanguage: HumanLanguage, unusedCodeApart: Boolean): WrittenProgram = {
    val overloads = PythonOverloads.renamed(program.expression, humanLanguage)
    val expression = PythonOverloads.named(program.expression, overloads)
    val (classes, script, classesAt, unused) = BeToPython.program(expression, humanLanguage, unusedCodeApart)
    val unusedName = BeProgram.unusedCodeName(1).universalInterpretation()
    WrittenProgram(kind, PythonModuleText.splitImports(script)._1,
      (classes :+ WrittenPart(PartRole.GlobalCode, BeEntityName.fromCodeString("main"), "main", script)) ++
        unused.map(WrittenPart(PartRole.UnusedCode, BeEntityName.fromCodeString(unusedName), unusedName, _)),
      ModuleMeta(visibilities = unshownVisibilities(expression), overloads = PythonOverloads.names(overloads)), classesAt)
  }

  override def diagnostics(program: ProgrammingStateBeExpression): Vector[it.evadid.vm.conversion.layer.PipelineDiagnostic] =
    PythonOverloads.diagnostics(program.expression)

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

  /** What Python cannot show of the program's visibilities: package-private members, and classes other than
    * package-private.
    */
  def unshownVisibilities(expression: BeExpression): Map[String, BeVisibility] =
    BeVisibility.ofMembers(expression).filter(_._2 == BeVisibility.Package) ++ BeVisibility.ofClasses(expression).filter(_._2 != BeVisibility.Package)
}
