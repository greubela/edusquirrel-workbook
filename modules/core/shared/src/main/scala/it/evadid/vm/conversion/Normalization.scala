package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.{PipelineDiagnosticKind, PipelineLayer, PipelineLocation, PipelineMessage, PipelineStepId, SourceSpan, StructurePath}
import it.evadid.vm.editing.commits.SourceDiff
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

  /** Each passage of `read` that `written` changes, at its whole lines in `read`, with a message naming each line it
    * changes, adds or leaves out (a line changed in place as `before → after`), except the lines changed in place that
    * a pattern reports at (`reported`, line numbers of `read`); a passage of blank lines and spacing only says so, one
    * whose changes the patterns report all is left out.
    */
  private def passages(read: String, written: String, reported: Set[Int]): Vector[(SourceSpan, LanguageMap[HumanLanguage])] = {
    // The nonblank lines of `text` in `region`, trimmed, with their line numbers.
    def lines(text: String, region: SourceDiff.Region): Vector[(Int, String)] = {
      val start = text.lastIndexOf('\n', region.start.offset - 1) + 1
      // An insertion within a line (as after its last character) belongs to that line; one at its start to none.
      val endBreak = text.indexOf('\n', if region.isEmpty then region.start.offset else region.end.offset - 1)
      val end = if region.isEmpty && start == region.start.offset then start else if endBreak < 0 then text.length else endBreak
      val first = text.substring(0, start).count(_ == '\n') + 1
      text.substring(start, end).linesIterator.zipWithIndex.map((line, index) => (first + index) -> line.trim).filter(_._2.nonEmpty).toVector
    }

    SourceDiff.spans(read, written).flatMap { span =>
      val (before, after) = (lines(read, span.committed), lines(written, span.shown))
      val runs = changedRuns(before.map(_._2), after.map(_._2))
      // Within a run of changed lines, the lines read and written pair up in order; the rest are left out or added.
      val changed = runs.flatMap((left, added) => left.zip(added)).map((at, now) => (before(at)._1, s"${before(at)._2} → ${after(now)._2}"))
        .filterNot((line, _) => reported(line)).map(_._2)
      val added = runs.flatMap((left, added) => added.drop(left.size)).map(after(_)._2)
      val left = runs.flatMap((left, added) => left.drop(added.size)).map(before(_)._2)

      def clauses(changes: String, adds: String, leaves: String) =
        Option.when(changed.nonEmpty)(changes + changed.mkString("; ")).toVector ++
          Option.when(added.nonEmpty)(adds + added.mkString("; ")) ++ Option.when(left.nonEmpty)(leaves + left.mkString("; "))

      val message =
        if runs.isEmpty then Some(PipelineMessage("Blank lines and spacing are adjusted.", "Leerzeilen und Abstände werden angepasst.",
          "Les lignes vides et les espacements sont ajustés."))
        else Option.when(changed.nonEmpty || added.nonEmpty || left.nonEmpty)(PipelineMessage(clauses("Changed: ", "Added: ", "Left out: ").mkString(". "),
          clauses("Geändert: ", "Eingefügt: ", "Weggelassen: ").mkString(". "), clauses("Modifié : ", "Ajouté : ", "Omis : ").mkString(". ")))
      val region = span.committed
      message.map(SourceSpan(region.start.offset, region.end.offset, region.start.line, region.end.line.max(region.start.line)) -> _)
    }
  }

  /** The runs of lines `before` and `after` do not share (by a longest common subsequence), each as the indices of
    * `before` it leaves out and of `after` it adds there.
    */
  private def changedRuns(before: Vector[String], after: Vector[String]): Vector[(Vector[Int], Vector[Int])] = {
    val longest = Array.ofDim[Int](before.size + 1, after.size + 1)
    for (i <- before.indices.reverse; j <- after.indices.reverse) longest(i)(j) =
      if before(i) == after(j) then longest(i + 1)(j + 1) + 1 else longest(i + 1)(j).max(longest(i)(j + 1))
    // Walks both from the start: a shared line ends a run, else the side the longest rest keeps goes on.
    Iterator.unfold((0, 0, Vector.empty[Int], Vector.empty[Int])) { (i, j, left, added) =>
      def ended = Option.when(left.nonEmpty || added.nonEmpty)(left -> added)

      if i == before.size && j == after.size then ended.map(run => Some(run) -> (i, j, Vector.empty, Vector.empty))
      else if i < before.size && j < after.size && before(i) == after(j) then Some(ended -> (i + 1, j + 1, Vector.empty, Vector.empty))
      else if j == after.size || i < before.size && longest(i + 1)(j) >= longest(i)(j + 1) then Some(None -> (i + 1, j, left :+ i, added))
      else Some(None -> (i, j + 1, left, added :+ j))
    }.flatten.toVector
  }
}
