package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage}
import it.evadid.homepage.webElements.editor.code.EvaEditor.{EvaConversionFailure, EvaEditorContext, EvaEditorEnvironment, EvaEditorLabels}
import it.evadid.core.util.logging.Logger
import it.evadid.core.util.logging.derived.PrintToStdLogger
import it.evadid.homepage.webElements.InteractionEditorTexts


/** Eva environments and editor contexts for specs: a silent logger, the given labels and page language (English). */
object EvaTestContext {
  private val logger = Logger.withNameAndPrefixes(Some("eva-spec"), PrintToStdLogger.printNothing)

  def environment(labels: EvaEditorLabels = EvaEditorLabels.fromContent(_ => Val("_"), InteractionEditorTexts.messages), human: Signal[HumanLanguage] = Val(English)): EvaEditorEnvironment =
    EvaEditorEnvironment(logger, labels, human)

  def apply(labels: EvaEditorLabels = EvaEditorLabels.fromContent(_ => Val("_"), InteractionEditorTexts.messages),
      marker: Signal[Option[EvaConversionFailure]] = Val(None), human: Signal[HumanLanguage] = Val(English)): EvaEditorContext =
    EvaEditorContext(environment(labels, human), EditorAppearance(), marker)
}
