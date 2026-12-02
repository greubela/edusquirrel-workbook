package it.evadid.vm.editing

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.parsing.source.{SourceParsing, SourceSpan}
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage
/** An owner's source (a Java class, a Python class or module) as the reading pipeline reads it ([[SourceParsing]]), for
  * editing: what the grammar cannot read and the owner's methods.
  */
object OwnerSources {
  /** Where `text` holds what the grammar cannot read. */
  def unreadableSpans(language: ProgrammingLanguage, text: String): Seq[SourceSpan] = language match {
    case Java => SourceParsing.parse(text, SourceLanguage.Java).unreadable.map(_.span)
    case Python => SourceParsing.parse(text, SourceLanguage.Python).unreadable.map(_.span)
    case other => throw IllegalArgumentException(s"$other has no structured sources.")
  }

  /** The methods of the first class (Java), or of the module or its only class (Python), each with an identity (name and
    * parameter types) and its span; `None` when `text` holds no such owner.
    */
  def methods(language: ProgrammingLanguage, text: String): Option[Vector[(String, SourceSpan)]] = language match {
    case Java => SourceParsing.parse(text, SourceLanguage.Java).declarations.topLevelClasses.headOption.map(_.functions.map { method =>
      (method.name + method.parameters.flatMap(_.typeText).mkString("(", ",", ")"), method.syntaxSpan)
    })
    case Python =>
      val declarations = SourceParsing.parse(text, SourceLanguage.Python).declarations
      val functions = declarations.topLevelClasses match {
        case Vector(only) => only.functions
        case _ => declarations.functions
      }
      Some(functions.map(function => function.name -> function.syntaxSpan))
    case other => throw IllegalArgumentException(s"$other has no structured sources.")
  }
}
