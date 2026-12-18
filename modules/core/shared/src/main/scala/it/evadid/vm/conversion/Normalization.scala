package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.{PipelineDiagnosticKind, PipelineLayer, PipelineLocation, PipelineMessage, PipelineStepId, SourceSpan, StructurePath}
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
      val result = StateConversion.rewritten(module.associatedLanguage)(state)
      result.toOption.collect { case written: ProgrammingStateTextBased if written.modules.size == 1 => written.modules.head.text }.flatMap { text =>
        val laidOut = ProgrammingStateConverter.formatted(module.withModuleText(text)).toOption.getOrElse(module.withModuleText(text))
        Option.when(laidOut.text != module.text) {
          val definitions = ConversionAnalysis.definitionsOf(Some(state))
          val reported = ConversionAnalysis.changes(result.stepDiagnostics, definitions)
          Normalization(state.withModule(laidOut), reported ++ passages(module.text, laidOut.text, reported.flatMap(_.location)
            .filter(_.module.forall(_ == module.module.id)).map(_.span.startLine).toSet).map { (span, message) =>
            val location = PipelineLocation(Some(module.module.id), span)
            ConversionChange(PipelineLayer.Writing, textStep, PipelineDiagnosticKind.Message, message,
              definitions.get(module.module.id).map((kind, defined) => StructurePath.at(defined, kind, span.start)), Some(location))
          })
        }
      }
    case _ => None
  }

  /** What `written` changes in `read`, line by line, each at its line in `read`: a line changed in place
    * (`before → after`, with the words it leaves out, adds or replaces; except where a pattern reports at that line: `reported`, line numbers of `read`), a line left
    * out, the lines added at one place (at the line they come before), the blank lines left out or added there, and once, at the first line it applies
    * to, that indentation and spacing change. Lines are compared trimmed, paired by a longest common subsequence.
    */
  private def passages(read: String, written: String, reported: Set[Int]): Vector[(SourceSpan, LanguageMap[HumanLanguage])] = {
    val (before, after) = (read.split("\n", -1).toVector, written.split("\n", -1).toVector)
    val starts = before.scanLeft(0)(_ + _.length + 1)

    // The span of the line at `index` of `read` (from 0), at the last line where `read` has no more.
    def at(index: Int) = {
      val line = index.min(before.size - 1)
      SourceSpan(starts(line), starts(line) + before(line).length, line + 1, line + 1)
    }

    def message(english: String, german: String, french: String) = PipelineMessage(english, german, french)

    val (runs, matched) = changedRuns(before.map(_.trim), after.map(_.trim))
    val lines = runs.flatMap { (start, left, added) =>
      val (leftLines, blanksLeft) = left.partition(before(_).trim.nonEmpty)
      val (addedLines, blanksAdded) = added.partition(after(_).trim.nonEmpty)
      // Lines added stand before the next line both share.
      val anchor = start + left.size
      val pairs = paired(leftLines.map(before(_).trim), addedLines.map(after(_).trim)).map((old, now) => leftLines(old) -> addedLines(now))
      val changed = pairs.filterNot((old, _) => reported(old + 1)).map { (old, now) =>
        val (was, is) = (before(old).trim, after(now).trim)
        val change = s"$was → $is"
        val how = wordChanges(was, is)

        def detailed(words: Vector[String]) = if words.isEmpty then "" else words.mkString(" (", ", ", ")")

        at(old) -> message(s"Changed${detailed(how.map(_._1))}: $change", s"Geändert${detailed(how.map(_._2))}: $change",
          s"Modifié${detailed(how.map(_._3))} : $change")
      }
      val leftOut = leftLines.filterNot(old => pairs.exists(_._1 == old)).map { old =>
        at(old) -> message(s"Left out: ${before(old).trim}", s"Weggelassen: ${before(old).trim}", s"Omis : ${before(old).trim}")
      }
      val inserted = Option(addedLines.filterNot(now => pairs.exists(_._2 == now)).map(after(_).trim)).filter(_.nonEmpty).map(_.mkString("; ")).map { text =>
        at(anchor) -> message(s"Added: $text", s"Eingefügt: $text", s"Ajouté : $text")
      }
      val blanks = Option.when(blanksLeft.nonEmpty)(at(blanksLeft.head) -> message(s"Blank lines left out: ${blanksLeft.size}",
        s"Leerzeilen weggelassen: ${blanksLeft.size}", s"Lignes vides omises : ${blanksLeft.size}")) ++
        Option.when(blanksAdded.nonEmpty)(at(anchor) -> message(s"Blank lines added: ${blanksAdded.size}",
          s"Leerzeilen eingefügt: ${blanksAdded.size}", s"Lignes vides ajoutées : ${blanksAdded.size}"))
      changed ++ leftOut ++ inserted ++ blanks
    }
    val spacing = matched.find((old, now) => before(old) != after(now)).map((old, _) => at(old) -> message(
      "Indentation and spacing are adjusted.", "Einrückung und Abstände werden angepasst.", "L’indentation et les espacements sont ajustés."))
    (lines ++ spacing).sortBy(_._1.start)
  }

  /** How `after` changes the words of `before` (names, numbers, single signs), in English, German and French: each run of
    * words left out, added, or replaced by others, by the same longest common subsequence as lines.
    */
  private def wordChanges(before: String, after: String): Vector[(String, String, String)] = {
    def words(line: String) = """\w+|\S""".r.findAllMatchIn(line).toVector

    val (was, is) = (words(before), words(after))

    // The text of the words at `indices` as the line spells them, spaces between them included.
    def spelled(line: String, found: Vector[scala.util.matching.Regex.Match], indices: Vector[Int]) =
      line.substring(found(indices.head).start, found(indices.last).end)

    changedRuns(was.map(_.matched), is.map(_.matched))._1.map { (_, left, added) =>
      if added.isEmpty then
        val text = spelled(before, was, left)
        (s"left out $text", s"$text weggelassen", s"$text omis")
      else if left.isEmpty then
        val text = spelled(after, is, added)
        (s"added $text", s"$text ergänzt", s"$text ajouté")
      else
        val (old, now) = (spelled(before, was, left), spelled(after, is, added))
        (s"$old becomes $now", s"$old wird zu $now", s"$old devient $now")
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
