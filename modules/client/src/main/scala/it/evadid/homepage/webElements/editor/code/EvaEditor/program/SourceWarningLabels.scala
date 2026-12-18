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
    text(InteractionEditorLabel.SourceWarning("Unsupported")), text(InteractionEditorLabel.SourceWarning("Redeclared")),
    text(InteractionEditorLabel.SourceWarning("Redefined"))).map {
    (unknown, unreadable, unsupported, redeclared, redefined) =>
      Map(SourceWarning.Kind.UnknownDependency -> unknown, SourceWarning.Kind.Unreadable -> unreadable,
        SourceWarning.Kind.Unsupported -> unsupported, SourceWarning.Kind.Redeclared -> redeclared, SourceWarning.Kind.Redefined -> redefined)
  }

  private val reasons: Signal[Map[UnsupportedReason, String]] = Signal.combineSeq(UnsupportedReason.values.toSeq.map(reason =>
    text(label(reason)).map(reason -> _))).map(_.toMap)

  val all: Signal[SourceWarningLabels.Texts] = kinds.combineWith(reasons, text(InteractionEditorLabel.SourceWarning("ReasonUnknown")))
    .map(SourceWarningLabels.Texts.apply)

  /** The entry translating `reason`, `SourceWarning-Reason<id>`, named literally so that the label check finds it. */
  private def label(reason: UnsupportedReason): LanguageMapContentId = reason match {
    case UnsupportedReason.Inheritance => InteractionEditorLabel.SourceWarning("ReasonInheritance")
    case UnsupportedReason.SpecialMethods => InteractionEditorLabel.SourceWarning("ReasonSpecialMethods")
    case UnsupportedReason.ObjectMethods => InteractionEditorLabel.SourceWarning("ReasonObjectMethods")
    case UnsupportedReason.ConstructorSelf => InteractionEditorLabel.SourceWarning("ReasonConstructorSelf")
    case UnsupportedReason.PythonClassBody => InteractionEditorLabel.SourceWarning("ReasonPythonClassBody")
    case UnsupportedReason.JavaClassBody => InteractionEditorLabel.SourceWarning("ReasonJavaClassBody")
    case UnsupportedReason.ClassMember => InteractionEditorLabel.SourceWarning("ReasonClassMember")
    case UnsupportedReason.AbstractClass => InteractionEditorLabel.SourceWarning("ReasonAbstractClass")
    case UnsupportedReason.ClassDecorators => InteractionEditorLabel.SourceWarning("ReasonClassDecorators")
    case UnsupportedReason.FunctionDecorators => InteractionEditorLabel.SourceWarning("ReasonFunctionDecorators")
    case UnsupportedReason.NestedFunctions => InteractionEditorLabel.SourceWarning("ReasonNestedFunctions")
    case UnsupportedReason.NoSharedStatement => InteractionEditorLabel.SourceWarning("ReasonNoSharedStatement")
    case UnsupportedReason.NoSharedExpression => InteractionEditorLabel.SourceWarning("ReasonNoSharedExpression")
  }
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
