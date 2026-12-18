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
          Normalization(state.withModule(laidOut), reported ++ passages(module.text, laidOut.text).map { (span, message) =>
            val location = PipelineLocation(Some(module.module.id), span)
            ConversionChange(PipelineLayer.Writing, textStep, PipelineDiagnosticKind.Message, message,
              definitions.get(module.module.id).map((kind, defined) => StructurePath.at(defined, kind, span.start)), Some(location))
          })
        }
      }
    case _ => None
  }

  /** Each passage of `read` that `written` changes, at its whole lines in `read`, with a message naming each line it
    * changes, adds or leaves out (a line changed in place as `before → after`); a passage of blank lines only says that
    * blank lines are adjusted.
    */
  private def passages(read: String, written: String): Vector[(SourceSpan, LanguageMap[HumanLanguage])] = {
    def lines(text: String, region: SourceDiff.Region): Vector[String] = {
      val start = text.lastIndexOf('\n', region.start.offset - 1) + 1
      // An insertion within a line (as after its last character) belongs to that line; one at its start to none.
      val endBreak = text.indexOf('\n', if region.isEmpty then region.start.offset else region.end.offset - 1)
      val end = if region.isEmpty && start == region.start.offset then start else if endBreak < 0 then text.length else endBreak
      text.substring(start, end).linesIterator.map(_.trim).filter(_.nonEmpty).toVector
    }

    SourceDiff.spans(read, written).map { span =>
      val (readLines, writtenLines) = (lines(read, span.committed), lines(written, span.shown))
      // Lines both sides share around the change (a region reaches to whole lines) are not part of it.
      val common = readLines.zip(writtenLines).takeWhile(_ == _).size
      val (readRest, writtenRest) = (readLines.drop(common), writtenLines.drop(common))
      val trailing = readRest.reverse.zip(writtenRest.reverse).takeWhile(_ == _).size
      val (before, after) = (readRest.dropRight(trailing), writtenRest.dropRight(trailing))
      val changed = before.zip(after).collect { case (old, now) if old != now => s"$old → $now" }
      val (added, left) = (after.drop(before.size), before.drop(after.size))

      def clauses(changes: String, adds: String, leaves: String) =
        (changes +: Vector.empty).filter(_ => changed.nonEmpty).map(_ + changed.mkString("; ")) ++
          Option.when(added.nonEmpty)(adds + added.mkString("; ")) ++ Option.when(left.nonEmpty)(leaves + left.mkString("; "))

      val message =
        if changed.isEmpty && added.isEmpty && left.isEmpty then
          PipelineMessage("Blank lines and spacing are adjusted.", "Leerzeilen und Abstände werden angepasst.",
            "Les lignes vides et les espacements sont ajustés.")
        else PipelineMessage(clauses("Changed: ", "Added: ", "Left out: ").mkString(". "),
          clauses("Geändert: ", "Eingefügt: ", "Weggelassen: ").mkString(". "), clauses("Modifié : ", "Ajouté : ", "Omis : ").mkString(". "))
      val region = span.committed
      SourceSpan(region.start.offset, region.end.offset, region.start.line, region.end.line.max(region.start.line)) -> message
    }
  }
}
