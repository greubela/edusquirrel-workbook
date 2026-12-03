package it.evadid.vm.editing.text

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.conversion.ParsedProgram
import it.evadid.vm.conversion.javacode.{JavaClassDef, JavaProgramParser, JavaUnparsable}
import it.evadid.vm.conversion.pythoncode.{PythonClassDef, PythonModuleText}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.parsing.source.{SourceLines, SourceSpan}

/** A program text as the owners the structure editors edit, read from its Parsed layer: Java's top-level classes, each
  * with the text before it (imports, comments, loose code) and the last one with the text after it; Python's
  * top-level classes and its module code (the text between and around them, [[PythonMethodEditing.module]], last).
  * [[joined]] writes owners back as one text, so `of(joined(owners)) == owners` for owners `of` gives: committing an
  * editor's owners keeps what it shows.
  */
object ProgramOwners {
  type Owners = Vector[(BeEntityName, String)]

  private val main = BeEntityName.fromCodeString("Main")

  /** The owners of `text`, read as `parsed` (its single module's trees). */
  def of(parsed: ParsedProgram, text: String): Owners = parsed match {
    case ParsedProgram.Java(read) =>
      // An unfinished class (not yet closed) is unreadable to the grammar: an unparsable statement starting with a class
      // header names it, and its owner runs up to the next class. An unclosed string or comment marks only where reading
      // stops, so the header is looked for in the text since the previous statement.
      val statements = read.program.classDefinitions.flatMap(_.statements)
      val lines = SourceLines(text)
      val owners = statements.zipWithIndex.flatMap {
        case (owner: JavaClassDef[?], _) => Some((owner.name, owner.span, true))
        case (unreadable: JavaUnparsable[?], index) =>
          val after = statements.lift(index - 1).fold(0)(_.span.end)
          val start = after + text.substring(after, unreadable.span.end).indexWhere(!_.isWhitespace).max(0)
          JavaProgramParser.declaredType(text.substring(start, unreadable.span.end)).map((_, lines.span(start, unreadable.span.end), false))
        case _ => None
      }
      java(text, owners.zipWithIndex.map { case ((name, span, closed), index) =>
        name -> (if closed then span else lines.span(span.start, owners.lift(index + 1).fold(text.length)(_._2.start)))
      })
    case ParsedProgram.Python(read) => python(text, read.program.globalCode.flatMap(_.statements).collect {
      case owner: PythonClassDef[?] => owner.name -> owner.span
    })
  }

  /** `owners` as one text: Java's classes, Python's module imports, classes and the rest of its module code
    * ([[PythonModuleText.join]]), separated by a blank line.
    */
  def joined(language: ProgrammingLanguage, owners: Owners): String = language match {
    case Python =>
      val (module, classes) = owners.partition(_._1 == PythonMethodEditing.module)
      PythonModuleText.join(classes.map(_._2.trim), module.map(_._2).mkString.trim)
    case _ => owners.map(_._2.trim).filter(_.nonEmpty).mkString("\n\n")
  }

  /** Owners of a name already present (by its parts) join that owner, so nothing of the text is lost. */
  private def distinct(owners: Vector[(String, String)]): Owners =
    owners.foldLeft(Vector.empty[(BeEntityName, String)]) { case (done, (name, text)) =>
      val key = BeEntityName.fromCodeString(name)
      done.indexWhere(_._1.universalInterpretation() == key.universalInterpretation()) match {
        case -1 => done :+ (key -> text)
        case index => done.updated(index, done(index)._1 -> (done(index)._2 + "\n\n" + text))
      }
    }

  private def java(text: String, classes: Vector[(String, SourceSpan)]): Owners =
    if classes.isEmpty then Option.when(text.trim.nonEmpty)(main -> text.trim).toVector
    else distinct(classes.zipWithIndex.map { case ((name, span), index) =>
      val start = if index == 0 then 0 else classes(index - 1)._2.end
      val end = if index == classes.size - 1 then text.length else span.end
      name -> text.substring(start, end).trim
    })

  private def python(text: String, classes: Vector[(String, SourceSpan)]): Owners = {
    val bounds = classes.map(_._2)
    val gaps = (0 +: bounds.flatMap(span => Vector(span.start, span.end)) :+ text.length).grouped(2).collect {
      case Vector(start, end) if start < end => text.substring(start, end).trim
    }.filter(_.nonEmpty).mkString("\n\n")
    distinct(classes.map((name, span) => name -> text.substring(span.start, span.end).trim)) :+ (PythonMethodEditing.module -> gaps)
  }
}
