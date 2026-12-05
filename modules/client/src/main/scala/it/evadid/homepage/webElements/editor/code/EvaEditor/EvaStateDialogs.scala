package it.evadid.homepage.webElements.editor.code.EvaEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.ConvertedState
import it.evadid.vm.conversion.layer.{PipelineDiagnosticKind, PipelineResult}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.programming.state.{ConvertibleToProgrammingState, ProgrammingState, PseudoProgrammingState}

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** The localized texts of the dialogs asking before Eva or a structure editor converts something that is not yet a state
  * of the shown language: a pseudo answer ([[EvaPseudoDialog]]) and a module in another language
  * ([[EvaStateDialogs.moduleDialog]]).
  */
final case class EvaStateDialogTexts(pseudoTitle: String, pseudoLegacy: String, pseudoEditor: String, changes: String,
    unchanged: String, dependencies: String, added: String, missing: String, unknown: String, convert: String,
    analysing: String, failed: String, moduleTitle: String, moduleDescription: String, moduleConvert: String,
    moduleOriginal: String, moduleCancel: String)

object EvaStateDialogTexts {
  def fromContent(text: LanguageMapContentId => Signal[String]): Signal[EvaStateDialogTexts] = Signal.combineSeq(Seq(
    "PseudoTitle", "PseudoLegacy", "PseudoEditor", "PseudoChanges", "PseudoUnchanged", "PseudoDependencies", "PseudoAdded",
    "PseudoMissing", "PseudoUnknown", "PseudoConvert", "PseudoAnalysing", "PseudoFailed", "ModuleTitle", "ModuleDescription",
    "ModuleConvert", "ModuleOriginal", "ModuleCancel").map(key => text(InteractionEditorLabel.EvaEditor(key)))).map {
    case Seq(a, b, c, d, e, f, g, h, i, j, k, l, m, n, o, p, q) => EvaStateDialogTexts(a, b, c, d, e, f, g, h, i, j, k, l, m, n, o, p, q)
    case other => throw IllegalStateException(s"${other.size} dialog texts")
  }
}

object EvaStateDialogs {
  /** What converting reports to the student: messages, losses and the relevant patterns of any step. */
  def changes(result: PipelineResult[?], human: HumanLanguage): Seq[String] = result.diagnostics.filter(_.kind match {
    case PipelineDiagnosticKind.AppliedPattern(_, relevant) => relevant
    case _ => true
  }).map(_.message.getInLanguage(human)).distinct

  private def names(dependencies: Iterable[BeDependency], human: HumanLanguage): String =
    dependencies.map(_.structureName.spelling(human)).toSeq.sorted.mkString(", ")

  /** The body of a dialog about `result`: what converting changes and the dependencies the conversion yields, or why it
    * fails.
    */
  def report(result: PipelineResult[ConvertedState], texts: EvaStateDialogTexts, human: HumanLanguage): Seq[Element] = {
    val found = changes(result, human)
    val listed = if found.isEmpty then Seq(p(cls := "eva-state-dialog__unchanged", texts.unchanged))
      else Seq(strong(texts.changes), ul(cls := "eva-state-dialog__changes", found.map(li(_))))
    val dependencies = result.toOption.toSeq.flatMap { converted =>
      def line(heading: String, value: String) = Option.when(value.nonEmpty)(div(cls := "eva-state-dialog__dependencies", strong(heading), " ", value))
      Seq(line(texts.dependencies, names(converted.dependencies, human)), line(texts.added, names(converted.added, human)),
        line(texts.missing, names(converted.missing, human)),
        line(texts.unknown, converted.unknown.fold("")(unknown => (unknown.rootClasses.map(_.name.spelling(human)) ++
          unknown.definedFunctions.map(_.functionTypeInfo.displayName.spelling(human))).distinct.sorted.mkString(", ")))).flatten
    }
    result.failure.fold(listed ++ dependencies)(failure => Seq(p(cls := "eva-state-dialog__failed", strong(texts.failed), ": ",
      failure.message.getInLanguage(human))))
  }

  /** A dialog (`role="alertdialog"`, labelled by its title) with `body` and `actions`. */
  def dialog(title: String, description: String, body: Seq[Modifier[HtmlElement]], actions: Seq[Element]): Element = {
    val id = s"eva-state-dialog-${java.util.UUID.randomUUID()}"
    div(cls := "eva-state-dialog", role := "alertdialog", aria.labelledBy := s"$id-title", aria.describedBy := s"$id-description",
      strong(idAttr := s"$id-title", cls := "eva-state-dialog__title", title),
      p(idAttr := s"$id-description", description),
      body,
      div(cls := "eva-state-dialog__actions", actions))
  }

  /** The dialog about showing `module`, written in `moduleLanguage`, in another language: what converting it reports
    * (`conversion`, pending while `None`), «Convert and display» (`convert`) and either «Show in original language»
    * (`original`, a tab switch to its language) or, without one, «Cancel» (`cancel`).
    */
  def moduleDialog(module: String, moduleLanguage: ProgrammingLanguage, conversion: Option[PipelineResult[ConvertedState]],
      texts: EvaStateDialogTexts, human: HumanLanguage, convert: () => Unit, original: Option[() => Unit], cancel: () => Unit): Element =
    dialog(texts.moduleTitle, texts.moduleDescription.replace("{module}", module).replace("{language}", moduleLanguage.toString),
      conversion.fold(Seq[Modifier[HtmlElement]](p(texts.analysing)))(report(_, texts, human)),
      Seq(button(typ := "button", cls := "eva-state-dialog__convert", texts.moduleConvert,
          disabled := !conversion.exists(_.toOption.nonEmpty), onClick --> (_ => convert())),
        original.fold(button(typ := "button", cls := "eva-state-dialog__cancel", texts.moduleCancel, onClick --> (_ => cancel())))(show =>
          button(typ := "button", cls := "eva-state-dialog__original", texts.moduleOriginal, onClick --> (_ => show())))))
}

/** Eva's question before a pseudo answer ([[PseudoProgrammingState]]) is converted: shown while the answer is a deployed
  * GdP answer, or the editor state it was opened with (an editor's own TEMPORARY state written while it is shown is not
  * asked about). It lists what converting changes and the dependencies it yields (the pipeline's
  * [[PseudoProgrammingState.converted]], computed in a Future); «Convert» writes the converted state, as long as the
  * answer is still the one asked about. Nothing converts it otherwise.
  */
final class EvaPseudoDialog(answer: Var[ProgrammingState], texts: Signal[EvaStateDialogTexts], human: Signal[HumanLanguage]) {
  private val opened = answer.now()

  /** The pseudo answer asked about. */
  val asked: Signal[Option[PseudoProgrammingState]] = answer.signal.map {
    case pseudo @ PseudoProgrammingState(_: ConvertibleToProgrammingState.CodeEditorState, _) => Option.when(pseudo == opened)(pseudo)
    case pseudo: PseudoProgrammingState => Some(pseudo)
    case _ => None
  }.distinct

  /** The answer asked about and its conversion, `None` while it is computed. */
  val conversion: Signal[Option[(PseudoProgrammingState, Option[PipelineResult[ConvertedState]])]] = asked.flatMapSwitch {
    case None => Val(None)
    case Some(pseudo) => EventStream.fromFuture(Future(pseudo.converted)).map(result => Some(pseudo -> Some(result)))
      .toSignal(Some(pseudo -> None))
  }

  /** Writes the converted state while the answer is still `pseudo`. */
  def convert(pseudo: PseudoProgrammingState, result: PipelineResult[ConvertedState]): Unit =
    if answer.now() == pseudo then result.toOption.foreach(converted => answer.set(converted.state))

  val element: Signal[Option[Element]] = conversion.combineWith(texts, human).map {
    case (None, _, _) => None
    case (Some((pseudo, result)), found, language) =>
      val description = pseudo.convertible match {
        case _: ConvertibleToProgrammingState.CodeEditorState => found.pseudoEditor
        case _ => found.pseudoLegacy
      }
      Some(EvaStateDialogs.dialog(found.pseudoTitle, description,
        result.fold(Seq[Modifier[HtmlElement]](p(found.analysing)))(EvaStateDialogs.report(_, found, language)),
        Seq(button(typ := "button", cls := "eva-state-dialog__convert", found.convert,
          disabled := !result.exists(_.toOption.nonEmpty), onClick --> (_ => result.foreach(convert(pseudo, _)))))))
  }
}
