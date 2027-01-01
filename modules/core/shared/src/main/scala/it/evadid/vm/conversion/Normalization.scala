package it.evadid.vm.conversion

import it.evadid.vm.diagnostics.{CodeLocation, Diagnostic}
import it.evadid.core.datastructures.language.MessageText
import it.evadid.vm.conversion.layer.{PipelineLayer, Messages, PipelineStepId, SourceLines, SourceSpan, StructurePath}
import it.evadid.vm.state.ProgrammingStateTextBased
import upickle.default.ReadWriter

/** What normalizing a Java or Python program of one module does ([[ProgrammingStateConverter.normalization]]): the
  * program read into the shared tree and written again by its own language's writer, laid out as formatting lays it
  * out, as `state`; with what that changes (`changes`): the relevant patterns reading and writing apply, then each
  * passage of the text that changes, located in the text that was read.
  */
final case class Normalization(state: ProgrammingStateTextBased, changes: Vector[ConversionChange]) derives ReadWriter

object Normalization {
  /** The step naming a changed passage among the changes: the text written differs from the text read there. */
  val textStep: PipelineStepId = PipelineStepId("normalized-text")

  /** The normalization of `state`: none for a program of several modules, one that does not read or write, or one that
    * normalizing does not change.
    */
  private[conversion] def of(state: ProgrammingStateTextBased): Option[Normalization] = state.singleModules match {
    case Vector(module) =>
      val result = StateConversion.normalized(state)
      result.toOption.collect { case written if written.modules.size == 1 => written.modules.head.text }.flatMap { text =>
        val laidOut = ProgrammingStateConverter.formatted(module.withModuleText(text)).toOption.getOrElse(module.withModuleText(text))
        Option.when(laidOut.text != module.text) {
          val definitions = ConversionAnalysis.definitionsOf(Some(state))
          val reported = ConversionAnalysis.changes(result.stepDiagnostics, definitions)
          Normalization(state.withModule(laidOut), reported ++ located(module, passages(module.text, laidOut.text, reported.flatMap(_.location)
            .filter(_.module == module.module.id).map(_.span.startLine).toSet), definitions))
        }
      }
    case _ => None
  }

  /** What writing the modules of `state` as the one module `merged` leaves out of each or changes there; what stands in
    * `merged` besides is another module's.
    */
  private[conversion] def merging(state: ProgrammingStateTextBased, merged: String, definitions: ConversionAnalysis.Definitions): Vector[ConversionChange] =
    state.singleModules.flatMap(module => located(module, passages(module.text, merged, Set.empty, alone = false), definitions))

  /** `passages` of `module` as changes of the writing. */
  private def located(module: ProgrammingStateTextBased.SingleModule, passages: Vector[(SourceSpan, MessageText)],
      definitions: ConversionAnalysis.Definitions): Vector[ConversionChange] = passages.map { (span, message) =>
    ConversionChange(PipelineLayer.Writing, textStep, Diagnostic.notice(message, Some(CodeLocation(module.module.id, span))),
      definitions.get(module.module.id).map((kind, defined) => StructurePath.at(defined, kind, span.start)))
  }

  /** What `written` changes in `read`, line by line, each at its line in `read`: a line changed in place
    * (`before → after`, with the words it leaves out, adds or replaces; except where a pattern reports at that line: `reported`, line numbers of `read`), a line left
    * out, the lines added at one place (at the first line left out there, which they replace, else at the line they come
    * before), the blank lines left out or added there, and once, at the first line it applies
    * to, that indentation and spacing change. Where `written` holds more than `read` (not `alone`), only lines changed or left
    * out are named. Lines are compared trimmed, paired by a longest common subsequence.
    */
  private def passages(read: String, written: String, reported: Set[Int], alone: Boolean = true): Vector[(SourceSpan, MessageText)] = {
    val (before, after) = (read.split("\n", -1).toVector, written.split("\n", -1).toVector)
    val lines = SourceLines(read)

    // The span of the line at `index` of `read` (from 0), at the last line where `read` has no more.
    def at(index: Int) = {
      val line = index.min(before.size - 1) + 1
      val start = lines.offset(line, 1)
      SourceSpan(start, start + before(line - 1).length, line, line)
    }

    val (runs, matched) = changedRuns(before.map(_.trim), after.map(_.trim))
    val changes = runs.flatMap { (start, left, added) =>
      val (leftLines, blanksLeft) = left.partition(before(_).trim.nonEmpty)
      val (addedLines, blanksAdded) = added.partition(after(_).trim.nonEmpty)
      // Lines added stand before the next line both share.
      val anchor = start + left.size
      val pairs = paired(leftLines.map(before(_).trim), addedLines.map(after(_).trim)).map((old, now) => leftLines(old) -> addedLines(now))
      val changed = pairs.filterNot((old, _) => reported(old + 1)).map { (old, now) =>
        val (was, is) = (before(old).trim, after(now).trim)
        val change = Messages.code(s"$was → $is")
        val how = wordChanges(was, is)
        at(old) -> (if how.isEmpty then Messages("NormalizedChanged", change)
        else Messages("NormalizedChangedWords", Messages.texts(how, ", "), change))
      }
      val leftOut = leftLines.filterNot(old => pairs.exists(_._1 == old)).map { old =>
        at(old) -> Messages("NormalizedLeftOut", Messages.code(before(old).trim))
      }
      // Lines added in place of lines left out stand where those did; lines only added, before the next line both share.
      val replaced = leftLines.find(old => !pairs.exists(_._1 == old))
      val inserted = Option(addedLines.filterNot(now => pairs.exists(_._2 == now)).map(after(_).trim)).filter(_.nonEmpty).map(_.mkString("; ")).map { text =>
        at(replaced.getOrElse(anchor)) -> Messages("NormalizedAdded", Messages.code(text))
      }
      val blanks = Option.when(blanksLeft.nonEmpty)(at(blanksLeft.head) -> Messages("NormalizedBlankLinesLeftOut", Messages.number(blanksLeft.size))) ++
        Option.when(blanksAdded.nonEmpty)(at(anchor) -> Messages("NormalizedBlankLinesAdded", Messages.number(blanksAdded.size)))
      if alone then changed ++ leftOut ++ inserted ++ blanks else changed ++ leftOut
    }
    val spacing = matched.find((old, now) => before(old) != after(now)).map((old, _) => at(old) -> Messages("NormalizedSpacing")).filter(_ => alone)
    (changes ++ spacing).sortBy(_._1.start)
  }

  /** How `after` changes the words of `before` (names, numbers, single signs): each run of words left out, added, or
    * replaced by others, by the same longest common subsequence as lines.
    */
  private def wordChanges(before: String, after: String): Vector[MessageText] = {
    def words(line: String) = """\w+|\S""".r.findAllMatchIn(line).toVector

    val (was, is) = (words(before), words(after))

    // The text of the words at `indices` as the line spells them, spaces between them included.
    def spelled(line: String, found: Vector[scala.util.matching.Regex.Match], indices: Vector[Int]) =
      line.substring(found(indices.head).start, found(indices.last).end)

    changedRuns(was.map(_.matched), is.map(_.matched))._1.map { (_, left, added) =>
      if added.isEmpty then
        Messages("NormalizedWordsLeftOut", Messages.code(spelled(before, was, left)))
      else if left.isEmpty then
        Messages("NormalizedWordsAdded", Messages.code(spelled(after, is, added)))
      else
        Messages("NormalizedWordsReplaced", Messages.code(spelled(before, was, left)), Messages.code(spelled(after, is, added)))
    }
  }

  /** The lines of `left` changed into lines of `added`, as pairs of their indices in order: each line of `left` with the
    * most similar line of `added` after the one paired before, if they share at least half of their characters.
    */
  private def paired(left: Vector[String], added: Vector[String]): Vector[(Int, Int)] = {
    def similarity(a: String, b: String) = {
      val shared = Array.ofDim[Int](a.length + 1, b.length + 1)
      for (i <- a.indices.reverse; j <- b.indices.reverse) shared(i)(j) =
        if a(i) == b(j) then shared(i + 1)(j + 1) + 1 else shared(i + 1)(j).max(shared(i)(j + 1))
      2.0 * shared(0)(0) / (a.length + b.length).max(1)
    }

    left.indices.foldLeft((Vector.empty[(Int, Int)], 0)) { case ((pairs, from), old) =>
      added.indices.drop(from).map(now => now -> similarity(left(old), added(now))).maxByOption(_._2).filter(_._2 >= 0.5)
        .fold((pairs, from))((now, _) => (pairs :+ (old -> now), now + 1))
    }._1
  }

  /** The runs of lines `before` and `after` do not share (by a longest common subsequence), each as the index of
    * `before` where it starts, the indices of `before` it leaves out and those of `after` it adds there; with the
    * pairs of indices of the lines both share.
    */
  private def changedRuns(before: Vector[String], after: Vector[String]): (Vector[(Int, Vector[Int], Vector[Int])], Vector[(Int, Int)]) = {
    val longest = Array.ofDim[Int](before.size + 1, after.size + 1)
    for (i <- before.indices.reverse; j <- after.indices.reverse) longest(i)(j) =
      if before(i) == after(j) then longest(i + 1)(j + 1) + 1 else longest(i + 1)(j).max(longest(i)(j + 1))

    // Walks both from the start: a shared line ends a run, else the side the longest rest keeps goes on.
    @annotation.tailrec
    def walk(i: Int, j: Int, start: Int, left: Vector[Int], added: Vector[Int], runs: Vector[(Int, Vector[Int], Vector[Int])],
        matched: Vector[(Int, Int)]): (Vector[(Int, Vector[Int], Vector[Int])], Vector[(Int, Int)]) = {
      def ended = if left.isEmpty && added.isEmpty then runs else runs :+ (start, left, added)

      if i == before.size && j == after.size then (ended, matched)
      else if i < before.size && j < after.size && before(i) == after(j) then walk(i + 1, j + 1, i + 1, Vector.empty, Vector.empty, ended, matched :+ (i -> j))
      else if j == after.size || i < before.size && longest(i + 1)(j) >= longest(i)(j + 1) then walk(i + 1, j, start, left :+ i, added, runs, matched)
      else walk(i, j + 1, start, left, added :+ j, runs, matched)
    }

    walk(0, 0, 0, Vector.empty, Vector.empty, Vector.empty, Vector.empty)
  }
}
