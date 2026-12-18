package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.{LanguageMapContentId, MessageText}

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.vm.analysis.SourceWarning
import it.evadid.vm.conversion.UnsupportedReason

/** Language-independent source diagnostics, resolved from the interactionEditor map; their reasons are core's texts
  * (`messages`).
  */
final class SourceWarningLabels(text: LanguageMapContentId => Signal[String], messages: Signal[MessageText => String]) {
  private val kinds: Signal[Map[SourceWarning.Kind, String]] = Signal.combine(
    text(InteractionEditorLabel.SourceWarning("UnknownUse")), text(InteractionEditorLabel.SourceWarning("Unreadable")),
    text(InteractionEditorLabel.SourceWarning("Unsupported")), text(InteractionEditorLabel.SourceWarning("Redeclared"))).map {
    (unknown, unreadable, unsupported, redeclared) =>
      Map(SourceWarning.Kind.UnknownDependency -> unknown, SourceWarning.Kind.Unreadable -> unreadable,
        SourceWarning.Kind.Unsupported -> unsupported, SourceWarning.Kind.Redeclared -> redeclared)
  }

  val all: Signal[SourceWarningLabels.Texts] = kinds.combineWith(messages, text(InteractionEditorLabel.SourceWarning("ReasonUnknown")))
    .map(SourceWarningLabels.Texts.apply)
}

object SourceWarningLabels {
  /** The texts of every warning kind, with places for the subject and, for unsupported code, the reason, core's texts in words (`messages`, for the
    * reasons reading states, [[UnsupportedReason.text]]); `unknownReason` stands in where a warning names none.
    */
  final case class Texts(kinds: Map[SourceWarning.Kind, String], messages: MessageText => String, unknownReason: String) {
    /** `warning`'s text: its subject, and its reason translated where the maps translate it, else as stated. */
    def message(warning: SourceWarning): String = {
      val reason = warning.reason.fold(unknownReason)(stated => messages(UnsupportedReason.text(stated)))
      kinds(warning.kind).filledIn(warning.kind match {
        case SourceWarning.Kind.Redeclared => Seq(warning.subject, warning.subject)
        case _ => Seq(warning.subject, reason)
      })
    }
  }
}
