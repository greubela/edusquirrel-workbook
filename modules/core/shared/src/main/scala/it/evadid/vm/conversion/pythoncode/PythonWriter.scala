package it.evadid.vm.conversion.pythoncode

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeVisibility
import it.evadid.vm.conversion.project.{ModuleMeta, SourceKind}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.{PipelineLayer, PipelineStepInfo}
import it.evadid.vm.conversion.writing.{LanguageWriter, PartRole, WrittenPart, WrittenProgram}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression
import scala.collection.immutable.VectorMap

/** Python modules ([[BeToPython.program]]): one part per class and the module code, whose startup runs in
  * `def main()`, as global code. A module of classes alone starts with the module code's imports. What Python cannot
  * show of the program's visibilities ([[unshownVisibilities]]) and the names it writes overloads under
  * ([[PythonOverloads]]) are the written program's meta information.
  */
private[conversion] object PythonWriter extends LanguageWriter {
  override val kind: SourceKind = SourceKind.PythonModule
  override val splittable: Boolean = true
  override val stepInfo: PipelineStepInfo = PipelineStepInfo("be-to-python", PipelineLayer.Writing, "Write Python", "Python schreiben")

  override def write(program: ProgrammingStateBeExpression, humanLanguage: HumanLanguage): WrittenProgram = {
    val overloads = PythonOverloads.renamed(program.expression, humanLanguage)
    val expression = PythonOverloads.named(program.expression, overloads)
    val (classes, script) = BeToPython.program(expression, humanLanguage)
    WrittenProgram(kind, PythonModuleText.splitImports(script)._1,
      classes :+ WrittenPart(PartRole.GlobalCode, BeEntityName.fromCodeString("main"), "main", script),
      ModuleMeta(visibilities = unshownVisibilities(expression), overloads = PythonOverloads.names(overloads)))
  }

  override def diagnostics(program: ProgrammingStateBeExpression): Vector[it.evadid.vm.conversion.layer.PipelineDiagnostic] =
    PythonOverloads.diagnostics(program.expression)

  /** The module code's leading imports (or, without it, the program's), then the classes, then the module code. */
  override def module(written: WrittenProgram, parts: Vector[WrittenPart]): String = {
    val classes = parts.filter(_.role != PartRole.GlobalCode).map(_.text)
    PythonModuleText.join(classes, parts.find(_.role == PartRole.GlobalCode).fold(if classes.isEmpty then "" else written.imports.getOrElse(""))(_.text))
  }

  /** The texts as Python states hold them: the classes keyed by their spelled names, and the module code. */
  def sources(written: WrittenProgram): (VectorMap[BeEntityName, String], String) =
    (VectorMap.from(written.classes.map(part => part.spelled -> part.text)), written.globalCode.fold("")(_.text))

  /** What Python cannot show of the program's visibilities: package-private members, and classes other than
    * package-private.
    */
  def unshownVisibilities(expression: BeExpression): Map[String, BeVisibility] =
    BeVisibility.ofMembers(expression).filter(_._2 == BeVisibility.Package) ++ BeVisibility.ofClasses(expression).filter(_._2 != BeVisibility.Package)
}
