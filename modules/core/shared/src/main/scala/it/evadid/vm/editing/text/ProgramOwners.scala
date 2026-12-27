package it.evadid.vm.editing.text

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.conversion.{DefinitionOrder, ParsedProgram, ProgrammingStateConverter}
import it.evadid.vm.state.ProgrammingStateTextBased
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.{SourceSpan, SourceText, StructureDefinition, StructurePath, StructureType}
import it.evadid.vm.conversion.project.SourceKind

/** A program text as the owners the structure editors edit, read from its Parsed layer ([[ParsedProgram.classes]]):
  * a Java compilation unit's top-level classes, each with the text before it (imports, comments, loose code) and the
  * last one with the text after it; in a module holding module code (Python's, Java's loose statements `.jsh`,
  * [[it.evadid.vm.conversion.project.SourceKind.holdsModuleCode]]), its top-level classes and its module code (the
  * text between and around them, [[PythonMethodEditing.module]], last). Each owner is read from ranges of the text, trimmed; a name defined twice and
  * Python's module code join theirs by a blank line.
  * [[written]] puts edited owners back where they were read from, so the rest of the text stays as written and
  * `of(written(owners)) == owners` for owners `of` gives: committing an editor's owners keeps what it shows.
  */
object ProgramOwners {
  type Owners = Vector[(BeEntityName, String)]

  /** Each owner with the ranges `[start, end)` of the text it is read from, in text order. */
  private type Placed = Vector[(BeEntityName, Vector[(Int, Int)])]

  /** Characters `[from, from + length)` of an owner's text, written at `at` in a program text. */
  final case class Piece(from: Int, at: Int, length: Int)

  /** A program text written from owners ([[written]]) with the pieces of each owner's text in it: its trimmed text, in
    * one piece or, for Python's module code, in the pieces its text joins by a blank line; an empty owner has none. The
    * structure editors place their fragments, marks and flags through it.
    */
  final case class Written(text: String, pieces: Vector[(BeEntityName, Vector[Piece])]) {
    private def of(owner: BeEntityName): Vector[Piece] = pieces.find(_._1 == owner).fold(Vector.empty)(_._2)

    /** Where `offset` of `owner`'s text is written: in the piece holding it, else at the end of the piece before it (the
      * blank line joining two pieces, trailing whitespace) or at the start of the first (leading whitespace).
      */
    def at(owner: BeEntityName, offset: Int): Option[Int] = {
      val found = of(owner)
      found.findLast(_.from <= offset).orElse(found.headOption).map(piece => piece.at + (offset - piece.from).max(0).min(piece.length))
    }

    /** The offset in `owner`'s text of `at` in [[text]], if one of its pieces holds it. */
    def offsetIn(owner: BeEntityName, at: Int): Option[Int] =
      of(owner).find(piece => piece.at <= at && at <= piece.at + piece.length).map(piece => piece.from + at - piece.at)
  }

  private val main = BeEntityName.fromCodeString("Main")

  /** The owners of `text`, read as `parsed` (its single module's trees), a module holding `moduleCode` or not. */
  def of(parsed: ParsedProgram, text: String, moduleCode: Boolean): Owners =
    placed(parsed, text, moduleCode).map((owner, ranges) => owner -> ranges.map((start, end) => text.substring(start, end)).mkString("\n\n"))

  /** `text`, read as `parsed`, with its owners replaced by `edited` (trimmed), position by position: each changed owner's
    * text replaces the range it was read from (in Python's module code, the range holding the whole change), so the
    * rest stays as written. Owners added or removed, emptied or without such a range are joined anew ([[joinedWritten]]).
    */
  def written(parsed: ParsedProgram, text: String, edited: Owners, moduleCode: Boolean): Written = {
    val current = placed(parsed, text, moduleCode)
    val replacements = Option.when(current.size == edited.size)(current.zip(edited)).flatMap(_.foldLeft(Option(Vector.empty[Option[Replacement]])) {
      case (done, ((_, ranges), (_, after))) => done.flatMap(found => replacement(text, ranges, after.trim).map(found :+ _))
    })
    replacements.fold(joinedWritten(parsed.language, moduleCode, text, current, edited)) { found =>
      // Each range with the length its replacement adds, in text order: a range moves by what those before it add.
      val ranges = current.zip(found).zipWithIndex.flatMap { case (((_, owned), replaced), owner) =>
        owned.zipWithIndex.map { case ((start, end), index) =>
          (owner, index, start, end, replaced.filter(_.range == index).fold(0)(change => change.code.length - (change.end - change.start)))
        }
      }.sortBy(_._3)
      val moved = ranges.zip(ranges.scanLeft(0)(_ + _._5)).map { case ((owner, index, start, end, added), shift) =>
        (owner, index) -> (start + shift, end + shift + added)
      }.toMap
      val pieces = edited.zipWithIndex.map { case ((name, after), owner) =>
        val placed = current(owner)._2.indices.map(index => moved(owner -> index)).toVector
        name -> placed.zip(placed.scanLeft(leading(after))((from, range) => from + range._2 - range._1 + 2))
          .map { case ((start, end), from) => Piece(from, start, end - start) }
      }
      Written(SourceText.replaced(text, found.flatten.map(change => (change.start, change.end, change.code))), pieces)
    }
  }

  /** `owners` as one new text, where [[written]] cannot place them, separated by a blank line: a compilation unit's
    * classes; module code with each class where it was read from (while the module code is unchanged), a new class next
    * to the one before it, and otherwise all classes after the module code; in Python, classes after the module code's
    * first script statement then move before it as [[DefinitionOrder]] allows ([[ordered]]).
    */
  private def joinedWritten(language: ProgrammingLanguage, moduleCode: Boolean, text: String, current: Placed, owners: Owners): Written = {
    val found = parts(language, moduleCode, text, current, owners)
    val at = found.scanLeft(0)((offset, part) => offset + part._3.length + 2)
    Written(found.map(_._3).mkString("\n\n"), owners.zipWithIndex.map { case ((name, _), owner) =>
      name -> found.zip(at).collect { case ((`owner`, from, part), offset) => Piece(from, offset, part.length) }
    })
  }

  /** The parts [[joinedWritten]] joins, in order: each owner's index, the part's offset in the owner's text and the part. */
  private def parts(language: ProgrammingLanguage, moduleCode: Boolean, text: String, current: Placed, owners: Owners): Vector[(Int, Int, String)] =
    if !moduleCode && !SourceKind.holdsModuleCode(language) then
      owners.indices.map(index => (index, leading(owners(index)._2), owners(index)._2.trim)).filter(_._3.nonEmpty).toVector
    else {
      val module = owners.indexWhere(_._1 == PythonMethodEditing.module)
      val classes = owners.indices.filterNot(_ == module).toVector
      val script = owners.lift(module).fold("")(_._2)
      val ranges = current.find(_._1 == PythonMethodEditing.module).fold(Vector.empty)(_._2)
      val read = ranges.map((start, end) => text.substring(start, end))
      val unchanged = script.trim == read.mkString("\n\n")
      val pieces = if unchanged then read.zip(read.scanLeft(leading(script))((from, piece) => from + piece.length + 2)).map((piece, from) => from -> piece)
      else Vector(leading(script) -> script.trim)
      // The index of the piece each class is written before: where it was read from, else next to a class before or after it.
      val known = classes.map(index => current.find((name, _) => unchanged && sameName(name, owners(index)._1))
        .map((_, placed) => ranges.count(_._1 < placed.headOption.fold(0)(_._1))))
      val anchors = known.indices.map(index => known(index).orElse(known.take(index).flatten.lastOption).orElse(known.drop(index).flatten.headOption)
        .getOrElse(pieces.size))
      val joined = (0 to pieces.size).toVector.flatMap { piece =>
        classes.indices.filter(anchors(_) == piece).map(index => (classes(index), leading(owners(classes(index))._2), owners(classes(index))._2.trim)) ++
          pieces.lift(piece).map((from, part) => (module, from, part))
      }.filter(_._3.nonEmpty)
      if language != Python then joined
      else ordered(joined, module, classes.indices.filter(known(_).isEmpty && known.forall(_.isEmpty)).map(classes).toSet)
    }

  /** `joined`, the parts of a Python module (`module` the module code's owner), with the classes after the module code's
    * first script statement moved before it, as [[DefinitionOrder]] reads the joined text: those of its definitions
    * block, up to the first class that stays or module definition after that statement (the module code keeps its
    * order). The owners `unplaced` were joined after the module code for want of a place, so what the script reads of
    * their names does not keep them there.
    */
  private def ordered(joined: Vector[(Int, Int, String)], module: Int, unplaced: Set[Int]): Vector[(Int, Int, String)] = {
    val text = joined.map(_._3).mkString("\n\n")
    val starts = joined.scanLeft(0)((offset, part) => offset + part._3.length + 2)

    def partOf(offset: Int) = starts.lastIndexWhere(_ <= offset).min(joined.size - 1)

    val parsed = ProgrammingStateTextBased.single(Python, text, Set.empty).parsed
    parsed.definitionStatements.map(statements => DefinitionOrder.of(statements.map(statement =>
      if unplaced(joined(partOf(statement.value.end - 1))._1) then statement.copy(binds = Set.empty) else statement))).flatMap { order =>
      val block = order.definitions.toSet
      order.rest.minByOption(_.start).flatMap { first =>
        val part = partOf(first.end - 1)
        // The parts after the first script statement, each as often as it holds statements, and whether they are in the block.
        val after = order.all.filter(_.start >= first.start).sortBy(_.start).map(span => partOf(span.end - 1) -> block(span))
        val moving = after.foldLeft((Vector.empty[Int], false)) { case ((done, blocked), (index, inBlock)) =>
          if blocked then (done, true)
          else if joined(index)._1 == module then (done, inBlock)
          else if inBlock then (done :+ index, false)
          else (done, true)
        }._1.distinct
        Option.when(moving.nonEmpty) {
          val (owner, from, code) = joined(part)
          val cut = (first.start - starts(part)).max(0)
          val rest = code.substring(cut)
          val split = Vector((owner, from, code.substring(0, cut).trim), (owner, from + cut + leading(rest), rest.trim))
          joined.indices.toVector.flatMap { index =>
            if index == part then (split.head +: moving.map(joined) :+ split.last).filter(_._3.nonEmpty)
            else if moving.contains(index) then Vector.empty
            else Vector(joined(index))
          }
        }
      }
    }.getOrElse(joined)
  }

  /** `text` (read as `parsed`) in [[DefinitionOrder]]'s order, where Python's module code sits on both sides of a class
    * and moving its definitions above its script statements changes the text; `None` otherwise. Each moved statement
    * keeps its comments and the whitespace before it.
    */
  def inDefinitionOrder(parsed: ParsedProgram, text: String): Option[String] = {
    val gaps = withModuleCode(text, parsed.classes).lastOption.fold(Vector.empty)(_._2)
    val split = parsed.classes.exists((_, span) => gaps.exists(_._2 <= span.start) && gaps.exists(_._1 >= span.end))
    parsed.definitionOrder.filter(_ => split && parsed.language == Python).flatMap { order =>
      val source = order.all.sortBy(_.start)
      Option.when(order.all != source) {
        val before = source.zip("" +: source.zip(source.drop(1)).map((previous, next) => text.substring(previous.end, next.start))).toMap
        text.substring(0, source.head.start) + order.all.zipWithIndex.map { (span, index) =>
          val separator = if index == 0 then "" else Some(before(span)).filter(_.contains('\n')).getOrElse("\n\n")
          separator + text.substring(span.start, span.end)
        }.mkString + text.substring(source.last.end)
      }
    }
  }

  /** The length of the whitespace `code` starts with, as `String.trim` trims it. */
  private def leading(code: String): Int = code.indexWhere(_ > ' ') match {
    case -1 => code.length
    case index => index
  }

  /** The key of the owner stored as `owner` once its text is `code`: a Java class is stored under the first class it
    * declares, unless `owner` or one of `others` already has that name (so an edited declaration keeps its position
    * under its new name); a Python class under the class it declares ([[PythonMethodEditing.ownerAfter]]); module code
    * stays.
    */
  def keyAfter(language: ProgrammingLanguage, owner: BeEntityName, code: String, others: Seq[BeEntityName]): BeEntityName =
    if owner == PythonMethodEditing.module then owner
    else if language == Python then PythonMethodEditing.ownerAfter(owner, code)
    else ProgrammingStateConverter.source(code, Java).declarations.classes.headOption
      .map(declared => BeEntityName.fromCodeString(declared.name))
      .filterNot(name => (owner +: others).exists(sameName(_, name))).getOrElse(owner)

  /** The definition path of the owner stored as `owner`: its class, or the module code. Drafts and structure edits
    * ([[StructureEdits]]) name owners by it.
    */
  def path(owner: BeEntityName): StructurePath =
    if owner == PythonMethodEditing.module then StructurePath.moduleCode
    else StructurePath(Vector(StructureDefinition(StructureType.Class, owner.spelling())))

  /** Whether two owner names name the same class (by their parts). */
  def sameName(left: BeEntityName, right: BeEntityName): Boolean = left.universalInterpretation() == right.universalInterpretation()

  /** A change of an owner's text: `[start, end)` of the program text, within the owner's range `range`, reads `code`. */
  private final case class Replacement(range: Int, start: Int, end: Int, code: String)

  /** How the `ranges` of `text` come to read `after`: no change, or one replacement within the range holding the whole
    * change, aligned to the change's start or to its end, preferably one leaving its range trimmed (a change at the
    * blank line joining two ranges of Python's module code belongs to the range it can be read back from); `None` when
    * no range holds it.
    */
  private def replacement(text: String, ranges: Vector[(Int, Int)], after: String): Option[Option[Replacement]] = {
    val before = ranges.map((start, end) => text.substring(start, end)).mkString("\n\n")
    if before == after then Some(None)
    else Option.when(after.nonEmpty) {
      val starts = ranges.scanLeft(0)((offset, range) => offset + range._2 - range._1 + 2)
      val shorter = before.length.min(after.length)
      val prefix = before.iterator.zip(after.iterator).takeWhile(_ == _).size
      val suffix = before.reverseIterator.zip(after.reverseIterator).takeWhile(_ == _).size.min(shorter)
      // The changed part `before[from, before.length - to)`, which `after[from, after.length - to)` replaces.
      val found = Vector(prefix -> suffix.min(shorter - prefix), prefix.min(shorter - suffix) -> suffix).flatMap { (from, to) =>
        ranges.indices.find(index => starts(index) <= from && before.length - to <= starts(index) + ranges(index)._2 - ranges(index)._1)
          .map(index => Replacement(index, ranges(index)._1 + from - starts(index), ranges(index)._1 + before.length - to - starts(index),
            after.substring(from, after.length - to)))
      }

      def trimmedAfter(change: Replacement) = {
        val (start, end) = ranges(change.range)
        val written = text.substring(start, change.start) + change.code + text.substring(change.end, end)
        written == written.trim
      }

      found.find(trimmedAfter).orElse(found.headOption).map(Some(_))
    }.flatten
  }

  /** The trimmed range of `text` within `[start, end)`, as `String.trim` trims; `None` when it holds only whitespace. */
  private def trimmed(text: String, start: Int, end: Int): Option[(Int, Int)] =
    (start until end).find(text(_) > ' ').map(from => from -> ((end - 1) to from by -1).find(text(_) > ' ').fold(from)(_ + 1))

  private def placed(parsed: ParsedProgram, text: String, moduleCode: Boolean): Placed =
    if parsed.language == Java && !moduleCode then java(text, parsed.classes) else withModuleCode(text, parsed.classes)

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

  private def withModuleCode(text: String, classes: Vector[(String, SourceSpan)]): Placed = {
    val bounds = classes.map(_._2)
    val gaps = (0 +: bounds.flatMap(span => Vector(span.start, span.end)) :+ text.length).grouped(2).collect {
      case Vector(start, end) if start < end => trimmed(text, start, end)
    }.flatten.toVector
    distinct(classes.map((name, span) => name -> trimmed(text, span.start, span.end).toVector)) :+ (PythonMethodEditing.module -> gaps)
  }
}
