package it.evadid.vm.editing

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.parsing.source.{SourceParsing, SourceSpan}
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
import it.evadid.vm.pipeline.javacode.{JavaClassDef, JavaCompilationUnit, JavaMethodDef}
import it.evadid.vm.pipeline.layer.Phase.Parsed
import it.evadid.vm.pipeline.parsed.ParsedAstElement
import it.evadid.vm.pipeline.pythoncode.{PythonClassDef, PythonFunctionDef, PythonModule}

/** An owner's source (a Java class, a Python class or module) as the reading pipeline reads it ([[SourceParsing]]), for
  * editing: what the grammar cannot read and the owner's methods.
  */
object OwnerSources {
  def tree(language: ProgrammingLanguage, text: String): ParsedAstElement = language match {
    case Java => SourceParsing.parse(text, SourceLanguage.Java).syntax
    case Python => SourceParsing.parse(text, SourceLanguage.Python).syntax
    case other => throw IllegalArgumentException(s"$other has no structured sources.")
  }

  /** Where `text` holds what the grammar cannot read. */
  def unreadableSpans(language: ProgrammingLanguage, text: String): Seq[SourceSpan] = language match {
    case Java => SourceParsing.parse(text, SourceLanguage.Java).unreadable.map(_.span)
    case Python => SourceParsing.parse(text, SourceLanguage.Python).unreadable.map(_.span)
    case other => throw IllegalArgumentException(s"$other has no structured sources.")
  }

  /** The methods of the first class (Java), or of the module or its only class (Python), each with an identity (name and
    * parameter types) and its span; `None` when `text` holds no such owner.
    */
  def methods(language: ProgrammingLanguage, text: String): Option[Vector[(String, SourceSpan)]] = tree(language, text) match {
    case unit: JavaCompilationUnit[?] => unit.statements.collectFirst { case owner: JavaClassDef[?] => owner.body.statements.collect {
      case method: JavaMethodDef[?] => (method.name + method.parameters.map(_.javaType).mkString("(", ",", ")"), method.span)
    } }
    case module: PythonModule[Parsed] @unchecked =>
      val owner = module.statements.collect { case owner: PythonClassDef[Parsed] => owner } match {
        case Vector(only) => only.body.statements
        case _ => module.statements
      }
      Some(owner.collect { case function: PythonFunctionDef[Parsed] => (function.name, function.span) })
    case _ => None
  }
}
