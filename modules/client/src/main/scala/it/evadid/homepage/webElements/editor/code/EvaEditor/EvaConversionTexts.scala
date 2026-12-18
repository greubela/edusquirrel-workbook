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
  * analysed (`pending`), the heading of the changes it lists (`changes`) and of what running changes (`runChanges`).
  */
final case class EvaConversionTexts(unparsable: String, unsupported: String, line: String, warnings: String, pending: String,
    changes: String, runChanges: String) {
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

  /** A language tab for converting to `target` (the answer as the commit before the switch writes it, drafts included):
    * disabled while pending and when blocked, warned with its changes, each quoting the `code` it changes. Without an
    * analysis (no worker), the tab is available and a switch reports its own failure.
    */
  def availability(target: Status[TargetConversion], human: HumanLanguage,
      code: ConversionChange => Option[String] = _ => None): Availability = target match {
    case Status.Pending => Availability.Pending(pending)
    case Status.Failed(_) | Status.Ready(TargetConversion.Lossless) => Availability.Available
    case Status.Ready(TargetConversion.Blocked(error, message)) => Availability.Disabled(describe(EvaConversionFailure(error, message), human))
    case Status.Ready(TargetConversion.WithChanges(found)) => Availability.Warned(listed(found, human, code))
  }

  /** `found` under the `changes` heading, one line each: where located, its definition and line, then the `code` it
    * changes, then what changes: `Main.draw(int), line 4: n++ – An increment i++ becomes i = i + 1.`
    */
  def listed(found: Seq[ConversionChange], human: HumanLanguage, code: ConversionChange => Option[String] = _ => None): String =
    listedUnder(changes, found, human, code)

  /** What running changes (`found`), under the `runChanges` heading as [[listed]]; `None` when it changes nothing. */
  def running(found: Seq[ConversionChange], human: HumanLanguage, code: ConversionChange => Option[String] = _ => None): Option[String] =
    Option.when(found.nonEmpty)(listedUnder(runChanges, found, human, code))

  /** One line per change of `found`, as [[listed]] lists them, without heading and bullets. */
  def lines(found: Seq[ConversionChange], human: HumanLanguage, code: ConversionChange => Option[String] = _ => None): Seq[String] =
    found.map { change =>
      val where = (change.path.map(_.label).toSeq ++ change.location.map(at => line.replace("{line}", at.span.startLine.toString)))
        .filter(_.nonEmpty).mkString(", ")
      (if where.isEmpty then "" else s"$where: ") + code(change).fold("")(_ + " – ") + change.message.getInLanguage(human)
    }.distinct

  private def listedUnder(heading: String, found: Seq[ConversionChange], human: HumanLanguage,
      code: ConversionChange => Option[String]): String =
    (heading +: lines(found, human, code).map("• " + _)).mkString("\n")
}

object EvaConversionTexts {
  /** The texts in the display language `text` resolves, for Eva and for a structure editor's commit button. */
  def fromContent(text: LanguageMapContentId => Signal[String]): Signal[EvaConversionTexts] =
    Signal.combine(text(InteractionEditorLabel.EvaEditor("ConversionUnparsable")),
        text(InteractionEditorLabel.EvaEditor("ConversionUnsupported")), text(InteractionEditorLabel.EvaEditor("ConversionLine")),
        text(InteractionEditorLabel.EvaEditor("ConversionWarnings")), text(InteractionEditorLabel.EvaEditor("ConversionPending")),
        text(InteractionEditorLabel.EvaEditor("ConversionChanges")), text(InteractionEditorLabel.EvaEditor("RunChanges")))
      .map(EvaConversionTexts.apply)
}
