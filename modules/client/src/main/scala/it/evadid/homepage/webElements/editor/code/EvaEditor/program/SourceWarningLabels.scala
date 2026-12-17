package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.vm.analysis.SourceWarning
import it.evadid.vm.conversion.UnsupportedReason

/** Language-independent source diagnostics, resolved from the blockeditor map. */
final class SourceWarningLabels(text: LanguageMapContentId => Signal[String]) {
  private val kinds: Signal[Map[SourceWarning.Kind, String]] = Signal.combine(
    text(InteractionEditorLabel.SourceWarning("UnknownUse")), text(InteractionEditorLabel.SourceWarning("Unreadable")),
    text(InteractionEditorLabel.SourceWarning("Unsupported")), text(InteractionEditorLabel.SourceWarning("Redeclared"))).map {
    (unknown, unreadable, unsupported, redeclared) =>
      Map(SourceWarning.Kind.UnknownDependency -> unknown, SourceWarning.Kind.Unreadable -> unreadable,
        SourceWarning.Kind.Unsupported -> unsupported, SourceWarning.Kind.Redeclared -> redeclared)
  }

  private val reasons: Signal[Map[UnsupportedReason, String]] = Signal.combineSeq(UnsupportedReason.values.toSeq.map(reason =>
    text(InteractionEditorLabel.SourceWarning("Reason-" + reason.id)).map(reason -> _))).map(_.toMap)

  val all: Signal[SourceWarningLabels.Texts] = kinds.combineWith(reasons, text(InteractionEditorLabel.SourceWarning("Reason-Unknown")))
    .map(SourceWarningLabels.Texts.apply)
}

object SourceWarningLabels {
  /** The texts of every warning kind, with `{name}` and `{reason}` to fill in, and of the reasons reading states
    * ([[UnsupportedReason]]); `unknownReason` stands in where a warning names none.
    */
  final case class Texts(kinds: Map[SourceWarning.Kind, String], reasons: Map[UnsupportedReason, String], unknownReason: String) {
    /** `warning`'s text: its subject, and its reason translated where the maps translate it, else as stated. */
    def message(warning: SourceWarning): String = {
      val reason = warning.reason.fold(unknownReason)(stated => UnsupportedReason.of(stated).flatMap(reasons.get).getOrElse(stated))
      kinds(warning.kind).replace("{name}", warning.subject).replace("{reason}", reason)
    }
  }
}
