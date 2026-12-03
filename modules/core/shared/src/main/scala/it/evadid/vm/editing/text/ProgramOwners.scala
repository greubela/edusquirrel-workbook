package it.evadid.vm.editing.text

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.conversion.ParsedProgram
import it.evadid.vm.conversion.pythoncode.PythonModuleText
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.parsing.source.SourceSpan

/** A program text as the owners the structure editors edit, read from its Parsed layer ([[ParsedProgram.classes]]):
  * Java's top-level classes, each with the text before it (imports, comments, loose code) and the last one with the
  * text after it; Python's top-level classes and its module code (the text between and around them,
  * [[PythonMethodEditing.module]], last). Each owner is read from ranges of the text, trimmed; a name defined twice and
  * Python's module code join theirs by a blank line.
  * [[written]] puts edited owners back where they were read from, so the rest of the text stays as written and
  * `of(written(owners)) == owners` for owners `of` gives: committing an editor's owners keeps what it shows.
  */
object ProgramOwners {
  type Owners = Vector[(BeEntityName, String)]

  /** Each owner with the ranges `[start, end)` of the text it is read from, in text order. */
  private type Placed = Vector[(BeEntityName, Vector[(Int, Int)])]

  private val main = BeEntityName.fromCodeString("Main")

  /** The owners of `text`, read as `parsed` (its single module's trees). */
  def of(parsed: ParsedProgram, text: String): Owners =
    placed(parsed, text).map((owner, ranges) => owner -> ranges.map((start, end) => text.substring(start, end)).mkString("\n\n"))

  /** `text`, read as `parsed`, with its owners replaced by `edited` (trimmed), position by position: each changed owner's
    * text replaces the range it was read from (in Python's module code, the range holding the whole change), so the
    * rest stays as written. Owners added or removed, emptied or without such a range are [[joined]].
    */
  def written(parsed: ParsedProgram, text: String, edited: Owners): String = {
    val current = placed(parsed, text)
    val replacements = Option.when(current.size == edited.size)(current.zip(edited)).flatMap(_.foldLeft(Option(Vector.empty[(Int, Int, String)])) {
      case (done, ((_, ranges), (_, after))) => done.flatMap(found => replacement(text, ranges, after.trim).map(found ++ _))
    })
    replacements.fold(joined(parsed.language, edited))(_.sortBy(-_._1).foldLeft(text) { case (done, (start, end, code)) =>
      done.substring(0, start) + code + done.substring(end)
    })
  }

  /** `owners` as one new text, where [[written]] cannot place them: Java's classes; Python's module imports, classes and
    * the rest of its module code ([[PythonModuleText.join]]: class bodies may use the imports); separated by a blank line.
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

  /** How the `ranges` of `text` come to read `after`: no change, or one replacement within the range holding the whole
    * change, aligned to the change's start or to its end; `None` when no range holds it.
    */
  private def replacement(text: String, ranges: Vector[(Int, Int)], after: String): Option[Vector[(Int, Int, String)]] = {
    val before = ranges.map((start, end) => text.substring(start, end)).mkString("\n\n")
    if before == after then Some(Vector.empty)
    else Option.when(after.nonEmpty) {
      val starts = ranges.scanLeft(0)((offset, range) => offset + range._2 - range._1 + 2)
      val shorter = before.length.min(after.length)
      val prefix = before.iterator.zip(after.iterator).takeWhile(_ == _).size
      val suffix = before.reverseIterator.zip(after.reverseIterator).takeWhile(_ == _).size.min(shorter)
      // The changed part `before[from, before.length - to)`, which `after[from, after.length - to)` replaces.
      Vector(prefix -> suffix.min(shorter - prefix), prefix.min(shorter - suffix) -> suffix).flatMap { (from, to) =>
        ranges.indices.find(index => starts(index) <= from && before.length - to <= starts(index) + ranges(index)._2 - ranges(index)._1)
          .map(index => (ranges(index)._1 + from - starts(index), ranges(index)._1 + before.length - to - starts(index),
            after.substring(from, after.length - to)))
      }.headOption.map(Vector(_))
    }.flatten
  }

  /** The trimmed range of `text` within `[start, end)`, as `String.trim` trims; `None` when it holds only whitespace. */
  private def trimmed(text: String, start: Int, end: Int): Option[(Int, Int)] =
    (start until end).find(text(_) > ' ').map(from => from -> ((end - 1) to from by -1).find(text(_) > ' ').fold(from)(_ + 1))

  private def placed(parsed: ParsedProgram, text: String): Placed = parsed match {
    case ParsedProgram.Java(_) => java(text, parsed.classes)
    case ParsedProgram.Python(_) => python(text, parsed.classes)
  }

  /** Owners of a name already present (by its parts) join that owner, so nothing of the text is lost. */
  private def distinct(owners: Vector[(String, Vector[(Int, Int)])]): Placed =
    owners.foldLeft(Vector.empty: Placed) { case (done, (name, ranges)) =>
      val key = BeEntityName.fromCodeString(name)
      done.indexWhere((existing, _) => sameName(existing, key)) match {
        case -1 => done :+ (key -> ranges)
        case index => done.updated(index, done(index)._1 -> (done(index)._2 ++ ranges))
      }
    }

  private def java(text: String, classes: Vector[(String, SourceSpan)]): Placed =
    if classes.isEmpty then trimmed(text, 0, text.length).map(range => main -> Vector(range)).toVector
    else distinct(classes.zipWithIndex.map { case ((name, span), index) =>
      val start = if index == 0 then 0 else classes(index - 1)._2.end
      val end = if index == classes.size - 1 then text.length else span.end
      name -> trimmed(text, start, end).toVector
    })

  private def python(text: String, classes: Vector[(String, SourceSpan)]): Placed = {
    val bounds = classes.map(_._2)
    val gaps = (0 +: bounds.flatMap(span => Vector(span.start, span.end)) :+ text.length).grouped(2).collect {
      case Vector(start, end) if start < end => trimmed(text, start, end)
    }.flatten.toVector
    distinct(classes.map((name, span) => name -> trimmed(text, span.start, span.end).toVector)) :+ (PythonMethodEditing.module -> gaps)
  }
}
