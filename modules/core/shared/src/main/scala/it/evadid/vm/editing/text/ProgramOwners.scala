package it.evadid.vm.editing.text

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.conversion.ParsedProgram
import it.evadid.vm.conversion.javacode.{JavaClassDef, JavaUnparsable}
import it.evadid.vm.conversion.pythoncode.{PythonClassDef, PythonModuleText}
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.parsing.source.{SourceParsing, SourceSpan}
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage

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
      val statements = read.program.classDefinitions.flatMap(_.statements)
      // An unfinished class (not yet closed) is unreadable to the grammar; its owner is named by the token structure.
      java(text, if statements.exists(_.isInstanceOf[JavaUnparsable[?]]) then
        SourceParsing.parse(text, SourceLanguage.Java).structured.topLevelClasses.map(owner => owner.name -> owner.span)
      else statements.collect { case owner: JavaClassDef[?] => owner.name -> owner.span })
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

  /** The key of the owner stored as `owner` once its text is `code`: a Java class is stored under the first class it
    * declares, unless `owner` or one of `others` already has that name (so an edited declaration keeps its position
    * under its new name); a Python class under the class it declares ([[PythonMethodEditing.ownerAfter]]); Python's
    * module code stays.
    */
  def keyAfter(language: ProgrammingLanguage, owner: BeEntityName, code: String, others: Seq[BeEntityName]): BeEntityName =
    if language == Python then PythonMethodEditing.ownerAfter(owner, code)
    else it.evadid.vm.conversion.ProgrammingStateConverter.source(code, Java).declarations.classes.headOption
      .map(declared => BeEntityName.fromCodeString(declared.name))
      .filterNot(name => (owner +: others).exists(sameName(_, name))).getOrElse(owner)

  /** Whether two owner names name the same class (by their parts). */
  def sameName(left: BeEntityName, right: BeEntityName): Boolean = left.universalInterpretation() == right.universalInterpretation()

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
