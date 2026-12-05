package it.evadid.vm.conversion

import it.evadid.vm.BeProgram
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.layer.PipelineResult
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.workbook.interactions.programming.state.{ProgrammingStateBeExpression, ProgrammingStateTextBased}

/** Tests' reading of one Java or Python text as written as a state's only module, through the conversion API
  * ([[ProgrammingStateConverter.read]]).
  */
object ReadText {
  def java(text: String, dependencies: Set[BeDependency] = Set.empty): PipelineResult[ReadProgram] =
    ProgrammingStateConverter.read(ProgrammingStateTextBased.single(Java, text, dependencies))

  def python(text: String, dependencies: Set[BeDependency] = Set.empty): PipelineResult[ReadProgram] =
    ProgrammingStateConverter.read(ProgrammingStateTextBased.single(Python, text, dependencies))

  def javaProgram(text: String, dependencies: Set[BeDependency] = Set.empty): ProgrammingStateBeExpression =
    java(text, dependencies).orThrow.program

  def pythonProgram(text: String, dependencies: Set[BeDependency] = Set.empty): BeProgram =
    BeProgram(python(text, dependencies).orThrow.program.expression)
}
