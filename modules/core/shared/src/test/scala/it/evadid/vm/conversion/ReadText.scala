package it.evadid.vm.conversion

import it.evadid.vm.BeProgram
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.layer.PipelineResult
import it.evadid.vm.conversion.project.SourceKind
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression

/** Tests' reading of one Java or Python text as a program's only module, through the conversion API
  * ([[ProgrammingStateConverter.read]]).
  */
object ReadText {
  def java(text: String, dependencies: Set[BeDependency] = Set.empty): PipelineResult[ReadProgram] =
    ProgrammingStateConverter.read(ProgrammingStateConverter.readText(text, SourceKind.JavaCompilationUnit, dependencies))

  def python(text: String, dependencies: Set[BeDependency] = Set.empty): PipelineResult[ReadProgram] =
    ProgrammingStateConverter.read(ProgrammingStateConverter.readText(text, SourceKind.PythonModule, dependencies))

  def javaProgram(text: String, dependencies: Set[BeDependency] = Set.empty): ProgrammingStateBeExpression =
    java(text, dependencies).orThrow.program

  def pythonProgram(text: String, dependencies: Set[BeDependency] = Set.empty): BeProgram =
    BeProgram(python(text, dependencies).orThrow.program.expression)
}
