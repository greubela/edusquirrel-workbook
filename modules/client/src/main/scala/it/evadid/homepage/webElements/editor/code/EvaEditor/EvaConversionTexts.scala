package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.Signal
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.webElements.basic.HtmlTabbedElement.Availability
import it.evadid.homepage.webElements.editor.code.EvaEditor.program.ProgramAnalyzer.Status
import it.evadid.vm.code.errors.ProgrammingConversionKind
import it.evadid.vm.conversion.{ConversionChange, TargetConversion}
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** The localized conversion texts of one display language, resolved together ([[EvaConversionTexts.fromContent]]):
  * the failures, the heading of a switch's changes (`warnings`), what a language tab says while its conversion is
  * analysed (`pending`), the heading of the changes it lists (`changes`) and of what committing drafts rewrites
  * (`rewrites`).
  */
final case class EvaConversionTexts(unparsable: String, unsupported: String, line: String, warnings: String, pending: String,
    changes: String, rewrites: String) {
  /** E.g. "This construct cannot be converted (line 3): while-else", the converter's message in `human`. */
  def describe(failure: EvaConversionFailure, human: HumanLanguage): String = {
    val summary = failure.error.kind match {
      case ProgrammingConversionKind.Unparsable => unparsable
      case ProgrammingConversionKind.UnsupportedConstruct => unsupported
    }
    val located = failure.error.line.fold(summary)(number => s"$summary (${line.replace("{line}", number.toString)})")
    val detail = failure.message.getInLanguage(human)
    if detail.isEmpty then located else s"$located: $detail"
  }

  /** A language tab for converting to `target`: disabled while pending and when blocked, warned with its changes and
    * with what the commit before the switch rewrites in the drafts (`rewritten`). Without an analysis (no worker), the
    * tab is available and a switch reports its own failure.
    */
  def availability(target: Status[TargetConversion], human: HumanLanguage, rewritten: Seq[ConversionChange] = Nil): Availability = {
    val converting = target match {
      case Status.Pending => Availability.Disabled(pending)
      case Status.Failed(_) | Status.Ready(TargetConversion.Lossless) => Availability.Available
      case Status.Ready(TargetConversion.Blocked(error, message)) => Availability.Disabled(describe(EvaConversionFailure(error, message), human))
      case Status.Ready(TargetConversion.WithChanges(found)) => Availability.Warned(listed(found, human))
    }
    committing(rewritten, human).fold(converting)(note => converting match {
      case Availability.Available => Availability.Warned(note)
      case Availability.Warned(found) => Availability.Warned(note + "\n" + found)
      case disabled => disabled
    })
  }

  /** `found` under the `changes` heading, one line each, where located prefixed by its definition: `Main.draw(int): …`. */
  def listed(found: Seq[ConversionChange], human: HumanLanguage): String = listedUnder(changes, found, human)

  /** What committing the drafts rewrites (`found`), under the `rewrites` heading; `None` when it rewrites nothing. */
  def committing(found: Seq[ConversionChange], human: HumanLanguage): Option[String] =
    Option.when(found.nonEmpty)(listedUnder(rewrites, found, human))

  private def listedUnder(heading: String, found: Seq[ConversionChange], human: HumanLanguage): String =
    (heading +: found.map(change => change.path.map(_.label).filter(_.nonEmpty).fold("")(_ + ": ") + change.message.getInLanguage(human))
      .distinct.map("• " + _)).mkString("\n")
}

object EvaConversionTexts {
  /** The texts in the display language `text` resolves, for Eva and for a structure editor's commit button. */
  def fromContent(text: LanguageMapContentId => Signal[String]): Signal[EvaConversionTexts] =
    Signal.combine(text(InteractionEditorLabel.EvaEditor("ConversionUnparsable")),
      text(InteractionEditorLabel.EvaEditor("ConversionUnsupported")), text(InteractionEditorLabel.EvaEditor("ConversionLine")),
      text(InteractionEditorLabel.EvaEditor("ConversionWarnings")), text(InteractionEditorLabel.EvaEditor("ConversionPending")),
      text(InteractionEditorLabel.EvaEditor("ConversionChanges")), text(InteractionEditorLabel.EvaEditor("CommitRewrites")))
      .map(EvaConversionTexts.apply)
}
