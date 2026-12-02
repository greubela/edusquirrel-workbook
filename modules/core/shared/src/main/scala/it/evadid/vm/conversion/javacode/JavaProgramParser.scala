package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.project.ModuleId
import it.evadid.vm.conversion.layer.{Origin, Phase}

import fastparse.Parsed
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.parsing.source.{JavaInputLimits, SourceLines}
import it.evadid.vm.conversion.layer.PipelineStepInfo
import it.evadid.vm.conversion.layer.ProgramParser

/** Module 2: reads Java modules ([[JavaGrammar]]); a module beyond the input limits that keep parsing bounded is one
  * unparsable statement.
  */
object JavaProgramParser extends ProgramParser[JavaCompilationUnit[Phase.Parsed]] {
  /** The reason of statements the grammar cannot read. */
  val unreadableStatement = "This Java code cannot be read."

  override val language: ProgrammingLanguage = AppLanguage.Java

  override protected val moduleStepInfo: PipelineStepInfo =
    PipelineStepInfo("java-parse-module", "Read a Java class", "Java-Klasse lesen")
  override protected val programStepInfo: PipelineStepInfo =
    PipelineStepInfo("java-parse-program", "Read a Java program", "Java-Programm lesen")

  override def parseModule(module: ModuleId, text: String): JavaCompilationUnit[Phase.Parsed] = {
    val whole = Origin.Source(module, SourceLines(text).span(0, text.length))
    JavaInputLimits.check(text) match {
      case Left(limit) => JavaCompilationUnit(whole, Vector(JavaUnparsable(Origin.Source(module, SourceLines(text).span(limit.offset,
        (limit.offset + 1).min(text.length))), limit.message)))
      case Right(_) => fastparse.parse(text, context => new JavaGrammar(text, module).compilationUnit(using context)) match {
        case Parsed.Success(unit, _) => unit
        case failure: Parsed.Failure => JavaCompilationUnit(whole, Vector(JavaUnparsable(whole, s"Java Parsing Error: ${failure.msg}")))
      }
    }
  }
}
