package it.evadid.homepage.webElements.editor.code.EvaEditor.program

import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.workbook.abstractions.InteractionEditorLabel

import com.raquo.laminar.api.L.*
import it.evadid.vm.analysis.SourceWarning

/** Language-independent source diagnostics, resolved from the blockeditor map. */
final class SourceWarningLabels(text: LanguageMapContentId => Signal[String]) {
  val all: Signal[Map[SourceWarning.Kind, String]] = Signal.combine(
    text(InteractionEditorLabel.SourceWarning("UnknownUse")), text(InteractionEditorLabel.SourceWarning("Unreadable")),
    text(InteractionEditorLabel.SourceWarning("Unsupported")), text(InteractionEditorLabel.SourceWarning("PrivateAccess")))
    .map { (unknown, unreadable, unsupported, privateAccess) =>
      Map(SourceWarning.Kind.UnknownDependency -> unknown, SourceWarning.Kind.Unreadable -> unreadable,
        SourceWarning.Kind.Unsupported -> unsupported, SourceWarning.Kind.PrivateAccess -> privateAccess)
    }
}
