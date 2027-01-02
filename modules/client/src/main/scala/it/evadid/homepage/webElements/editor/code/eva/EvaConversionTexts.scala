package it.evadid.homepage.webElements.editor.code.eva

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import com.raquo.laminar.api.L.Signal
import it.evadid.core.datastructures.language.{LanguageMapContentId, MessageText}
import it.evadid.homepage.webElements.basic.HtmlTabbedElement.Availability
import it.evadid.core.datastructures.state.Loadable
import it.evadid.vm.conversion.{ConversionChange, Consequence}
import it.evadid.vm.diagnostics.{Diagnostic, DiagnosticKind}
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** The localized conversion texts of one display language, resolved together ([[EvaConversionTexts.fromContent]]):
  * the failures, the heading of a switch's changes (`warnings`), what a language tab says while its conversion is
  * analysed (`pending`), the heading of the changes it lists (`changes`), of what running changes (`runChanges`), of what
  * downloading changes (`downloadChanges`) and of
  * the errors blocking a switch (`blocked`) or a download (`downloadBlocked`), the summary of a switch done with changes (`switched`: the language, then
  * how many), and how the converter's messages read in that language (`message`). Every list of
  * [messages](../../../../../../../../../../docs/lookandfeel/messages.md#wording) is formatted here: [[lines]] for changes,
  * [[errors]] for errors.
  */
final case class EvaConversionTexts(unparsable: String, unsupported: String, line: String, warnings: String, pending: String,
    changes: String, runChanges: String, message: MessageText => String, blocked: String = "", switched: String = "", normalized: String = "",
    downloadChanges: String = "", downloadBlocked: String = "") {
  /** E.g. "This construct cannot be converted (line 3): while-else", with the converter's message. */
  def describe(failure: Diagnostic): String = {
    val summary = if failure.kind == DiagnosticKind.Unreadable then unparsable else unsupported
    val located = failure.location.fold(summary)(at => s"$summary (${line.filledIn(Seq(at.span.startLine.toString))})")
    val detail = message(failure.message)
    if detail.isEmpty then located else s"$located: $detail"
  }

  /** A language tab for converting to `target` (the answer as the commit before the switch writes it, drafts included):
    * disabled while pending and when blocked, warned with its changes, each quoting the `code` it changes. Without an
    * analysis (no worker), the tab is available and a switch reports its own failure.
    */
  def availability(target: Loadable[Consequence],
      code: ConversionChange => Option[String] = _ => None): Availability = available(target, listed(_, code), blocked)

  /** A download that does `target` ([[it.evadid.vm.conversion.ProgramDownload.consequence]]): disabled when blocked, warned
    * with its changes, available while pending (a click tries it, and it reports its own failure).
    */
  def download(target: Loadable[Consequence]): Availability = target match {
    case Loadable.Pending => Availability.Available
    case known => available(known, listedUnder(downloadChanges, _, _ => None), downloadBlocked)
  }

  private def available(target: Loadable[Consequence], changed: Seq[ConversionChange] => String, heading: String): Availability = target match {
    case Loadable.Pending => Availability.Pending(pending)
    case Loadable.Failed(_) | Loadable.Ready(Consequence.Unchanged) => Availability.Available
    case Loadable.Ready(Consequence.Blocked(found)) => Availability.Disabled(blockedBy(found, heading))
    case Loadable.Ready(Consequence.Changes(found)) => Availability.Warned(changed(found))
  }

  /** The errors `found` that block a switch (another action with its own `heading`), under the `blocked` heading, one line each as [[errors]] lists them. */
  def blockedBy(found: Seq[Diagnostic], heading: String = blocked): String = (heading +: errors(found).map("• " + _)).mkString("\n")

  /** One line per error of `found`: its line where it has a place, then what it says:
    * `line 4: “int y = = ;” cannot be read: …`.
    */
  def errors(found: Seq[Diagnostic]): Seq[String] = found.map { error =>
    val at = error.location.map(found => line.filledIn(Seq(found.span.startLine.toString)))
    at.fold("")(_ + ": ") + message(error.message)
  }.distinct

  /** The summary of a switch to `language` that made `count` changes. */
  def switchedTo(language: String, count: Int): String = switched.filledIn(Seq(language, count.toString))

  /** The summary of a normalization that made `count` changes. */
  def normalizedWith(count: Int): String = normalized.filledIn(Seq(count.toString))

  /** `found` under the `changes` heading, one line each: where located, its definition and line, then the `code` it
    * changes, then what changes: `Main.draw(int), line 4: n++ – An increment i++ becomes i = i + 1.`
    */
  def listed(found: Seq[ConversionChange], code: ConversionChange => Option[String] = _ => None): String =
    listedUnder(changes, found, code)

  /** What running changes (`found`), under the `runChanges` heading as [[listed]]; `None` when it changes nothing. */
  def running(found: Seq[ConversionChange], code: ConversionChange => Option[String] = _ => None): Option[String] =
    Option.when(found.nonEmpty)(listedUnder(runChanges, found, code))

  /** One line per change of `found`, as [[listed]] lists them, without heading and bullets. */
  def lines(found: Seq[ConversionChange], code: ConversionChange => Option[String] = _ => None): Seq[String] =
    found.map { change =>
      val where = (change.path.map(_.label).toSeq ++ change.location.map(at => line.filledIn(Seq(at.span.startLine.toString))))
        .filter(_.nonEmpty).mkString(", ")
      (if where.isEmpty then "" else s"$where: ") + code(change).fold("")(_ + " – ") + message(change.message)
    }.distinct

  private def listedUnder(heading: String, found: Seq[ConversionChange],
      code: ConversionChange => Option[String]): String =
    (heading +: lines(found, code).map("• " + _)).mkString("\n")
}

object EvaConversionTexts {
  /** The texts in the display language `text` resolves, for Eva and for a structure editor's commit button. */
  def fromContent(text: LanguageMapContentId => Signal[String], messages: Signal[MessageText => String]): Signal[EvaConversionTexts] =
    Signal.combine(text(InteractionEditorLabel.EvaEditor("ConversionUnparsable")),
        text(InteractionEditorLabel.EvaEditor("ConversionUnsupported")), text(InteractionEditorLabel.EvaEditor("ConversionLine")),
        text(InteractionEditorLabel.EvaEditor("ConversionWarnings")), text(InteractionEditorLabel.EvaEditor("ConversionPending")),
        text(InteractionEditorLabel.EvaEditor("ConversionChanges")), text(InteractionEditorLabel.EvaEditor("RunChanges")), messages,
        text(InteractionEditorLabel.EvaEditor("ConversionBlocked")).combineWith(text(InteractionEditorLabel.EvaEditor("Switched")),
          text(InteractionEditorLabel.EvaEditor("Normalized")), text(InteractionEditorLabel.EvaEditor("DownloadChanges")), text(InteractionEditorLabel.EvaEditor("DownloadFailed"))))
      .map { case (unparsable, unsupported, line, warnings, pending, changes, runChanges, message, (blocked, switched, normalized, downloadChanges, downloadFailed)) =>
        EvaConversionTexts(unparsable, unsupported, line, warnings, pending, changes, runChanges, message, blocked, switched, normalized, downloadChanges, s"$downloadFailed:")
      }
}
