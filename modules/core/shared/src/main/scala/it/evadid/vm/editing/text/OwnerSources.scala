package it.evadid.vm.editing.text

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath}
import it.evadid.vm.parsing.source.SourceSpan
/** An owner's source (a Java class, a Python class or module) as the conversion API reads it ([[it.evadid.vm.conversion.ProgrammingStateConverter.source]]), for
  * editing: what the grammar cannot read and the owner's methods.
  */
object OwnerSources {
  /** Where `text` holds what the grammar cannot read. */
  def unreadableSpans(language: ProgrammingLanguage, text: String): Seq[SourceSpan] = language match {
    case Java => ProgrammingStateConverter.source(text, Java).unreadable
    case Python => ProgrammingStateConverter.source(text, Python).unreadable
    case other => throw IllegalArgumentException(s"$other has no structured sources.")
  }

  /** The methods of the first class (Java), or of the module or its only class (Python), each with the step of its
    * definition path ([[StructurePath.functionDefinition]]: name, and Java's parameter types) and its span; `None` when
    * `text` holds no such owner.
    */
  def methods(language: ProgrammingLanguage, text: String): Option[Vector[(StructureDefinition, SourceSpan)]] = language match {
    case Java => ProgrammingStateConverter.source(text, Java).declarations.topLevelClasses.headOption.map(_.functions.map { method =>
      (StructurePath.functionDefinition(method, Java), method.syntaxSpan)
    })
    case Python =>
      val declarations = ProgrammingStateConverter.source(text, Python).declarations
      val functions = declarations.topLevelClasses match {
        case Vector(only) => only.functions
        case _ => declarations.functions
      }
      Some(functions.map(function => StructurePath.functionDefinition(function, Python) -> function.syntaxSpan))
    case other => throw IllegalArgumentException(s"$other has no structured sources.")
  }
}
