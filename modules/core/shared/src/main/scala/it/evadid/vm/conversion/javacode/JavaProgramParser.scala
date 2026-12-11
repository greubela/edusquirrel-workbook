package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.project.{ModuleId, SourceKind}
import it.evadid.vm.conversion.layer.{Origin, Phase}

import fastparse.Parsed
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.layer.SourceLines
import it.evadid.vm.conversion.layer.{PipelineLayer, PipelineStepInfo}
import it.evadid.vm.conversion.layer.ProgramParser

/** Module 2: reads Java modules ([[JavaGrammar]]); a module beyond the input limits that keep parsing bounded is one
  * unparsable statement.
  */
private[conversion] object JavaProgramParser extends ProgramParser[JavaCompilationUnit[Phase.Parsed]] {
  /** The reason of statements the grammar cannot read. */
  val unreadableStatement = "This Java code cannot be read."

  override val language: ProgrammingLanguage = AppLanguage.Java

  override protected val moduleStepInfo: PipelineStepInfo =
    PipelineStepInfo("java-parse-module", PipelineLayer.Parsed, "Read a Java class", "Java-Klasse lesen")

  /** The type whose declaration `text` starts with (`public class Shape {` …), read by the grammar's header rule: what
    * names an unfinished class, which the grammar cannot read as a whole.
    */
  def declaredType(text: String): Option[String] =
    fastparse.parse(text, context => new JavaGrammar(text, ModuleId.forKind(SourceKind.JavaCompilationUnit)).typeHeader(using context)) match {
      case Parsed.Success(name, _) => Some(name)
      case _: Parsed.Failure => None
    }

  /** The type `text` spells as declarations write it (`List<Server<T>>`), read by the grammar's type rule. */
  def typeOf(text: String): Option[JavaType] =
    fastparse.parse(text, context => new JavaGrammar(text, ModuleId.forKind(SourceKind.JavaCompilationUnit)).typeOnly(using context)) match {
      case Parsed.Success(read, _) => Some(read)
      case _: Parsed.Failure => None
    }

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
