package it.evadid.homepage.webElements.editor.code.eva

import it.evadid.vm.diagnostics.DiagnosticKind
import it.evadid.vm.conversion.LanguageProfile
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.{LanguageMapContentId, MessageText}
import it.evadid.vm.code.defining.BeDependency
import it.evadid.core.datastructures.state.Loadable
import it.evadid.vm.conversion.{ConversionChange, ConvertedState, Consequence}
import it.evadid.vm.conversion.layer.{PipelineResult}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.vm.state.{ConvertibleToProgrammingState, ProgrammingState, PseudoProgrammingState}

import java.util.UUID
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** The localized texts of the dialogs asking before Eva or a structure editor converts something that is not yet a state
  * of the shown language: a pseudo answer ([[EvaPseudoDialog]]), a module in another language
  * ([[EvaStateDialogs.moduleDialog]]) and an answer in another language than the workbook's
  * ([[EvaStateDialogs.languageDialog]]). Only [[EvaStateDialogTexts.fromContent]] makes one, with a text for every label,
  * so each lookup finds its text by construction. `message` resolves what converting reports in the same language.
  */
final case class EvaStateDialogTexts private(private val texts: Map[LanguageMapContentId, String], message: MessageText => String) {

  import EvaStateDialogTexts.*

  def pseudoTitle: String = texts(PseudoTitle)

  def pseudoLegacy: String = texts(PseudoLegacy)

  def pseudoEditor: String = texts(PseudoEditor)

  def changes: String = texts(PseudoChanges)

  def unchanged: String = texts(PseudoUnchanged)

  def dependencies: String = texts(PseudoDependencies)

  def added: String = texts(PseudoAdded)

  def missing: String = texts(PseudoMissing)

  def unknown: String = texts(PseudoUnknown)

  def convert: String = texts(PseudoConvert)

  def analysing: String = texts(PseudoAnalysing)

  def failed: String = texts(PseudoFailed)

  def moduleTitle: String = texts(ModuleTitle)

  def moduleDescription: String = texts(ModuleDescription)

  def moduleConvert: String = texts(ModuleConvert)

  def moduleOriginal: String = texts(ModuleOriginal)

  def moduleCancel: String = texts(ModuleCancel)

  def languageTitle: String = texts(LanguageTitle)

  def languageDescription: String = texts(LanguageDescription)

  def languageConvert: String = texts(LanguageConvert)

  def languageKeep: String = texts(LanguageKeep)
}

object EvaStateDialogTexts {
  private val PseudoTitle = InteractionEditorLabel.EvaEditor("PseudoTitle")
  private val PseudoLegacy = InteractionEditorLabel.EvaEditor("PseudoLegacy")
  private val PseudoEditor = InteractionEditorLabel.EvaEditor("PseudoEditor")
  private val PseudoChanges = InteractionEditorLabel.EvaEditor("PseudoChanges")
  private val PseudoUnchanged = InteractionEditorLabel.EvaEditor("PseudoUnchanged")
  private val PseudoDependencies = InteractionEditorLabel.EvaEditor("PseudoDependencies")
  private val PseudoAdded = InteractionEditorLabel.EvaEditor("PseudoAdded")
  private val PseudoMissing = InteractionEditorLabel.EvaEditor("PseudoMissing")
  private val PseudoUnknown = InteractionEditorLabel.EvaEditor("PseudoUnknown")
  private val PseudoConvert = InteractionEditorLabel.EvaEditor("PseudoConvert")
  private val PseudoAnalysing = InteractionEditorLabel.EvaEditor("PseudoAnalysing")
  private val PseudoFailed = InteractionEditorLabel.EvaEditor("PseudoFailed")
  private val ModuleTitle = InteractionEditorLabel.EvaEditor("ModuleTitle")
  private val ModuleDescription = InteractionEditorLabel.EvaEditor("ModuleDescription")
  private val ModuleConvert = InteractionEditorLabel.EvaEditor("ModuleConvert")
  private val ModuleOriginal = InteractionEditorLabel.EvaEditor("ModuleOriginal")
  private val ModuleCancel = InteractionEditorLabel.EvaEditor("ModuleCancel")
  private val LanguageTitle = InteractionEditorLabel.EvaEditor("LanguageTitle")
  private val LanguageDescription = InteractionEditorLabel.EvaEditor("LanguageDescription")
  private val LanguageConvert = InteractionEditorLabel.EvaEditor("LanguageConvert")
  private val LanguageKeep = InteractionEditorLabel.EvaEditor("LanguageKeep")
  private val all = Seq(PseudoTitle, PseudoLegacy, PseudoEditor, PseudoChanges, PseudoUnchanged, PseudoDependencies, PseudoAdded,
    PseudoMissing, PseudoUnknown, PseudoConvert, PseudoAnalysing, PseudoFailed, ModuleTitle, ModuleDescription, ModuleConvert,
    ModuleOriginal, ModuleCancel, LanguageTitle, LanguageDescription, LanguageConvert, LanguageKeep)

  def fromContent(text: LanguageMapContentId => Signal[String], messages: Signal[MessageText => String]): Signal[EvaStateDialogTexts] =
    Signal.combineSeq(all.map(id => text(id).map(id -> _))).combineWith(messages)
      .map((texts, message) => EvaStateDialogTexts(texts.toMap, message))
}

object EvaStateDialogs {
  /** `item` asked about, with what converting it reports: `None` while that is computed. */
  final case class Asked[A](item: A, conversion: Option[PipelineResult[ConvertedState]])

  /** The item `asking` names, with what converting it (`convert`) reports, computed in a Future for each item asked. */
  def asking[A](asking: Signal[Option[A]])(convert: A => PipelineResult[ConvertedState]): Signal[Option[Asked[A]]] =
    asking.flatMapSwitch {
      case None => Val(None)
      case Some(item) => EventStream.fromFuture(Future(convert(item))).map(result => Some(Asked(item, Some(result))))
        .toSignal(Some(Asked(item, None)))
    }

  /** What converting reports to the student: messages, losses and the relevant patterns of any step (behavior differences
    * are warnings of the editor's gutter, not changes).
    */
  def changes(result: PipelineResult[?], message: MessageText => String): Seq[String] = result.diagnostics.filter(_.kind match {
    case DiagnosticKind.AppliedPattern(_, relevant) => relevant
    case _: DiagnosticKind.BehaviorDifference => false
    case _ => true
  }).map(found => message(found.message)).distinct

  private def names(dependencies: Iterable[BeDependency], human: HumanLanguage): String =
    dependencies.map(_.structureName.spelling(human)).toSeq.sorted.mkString(", ")

  /** The body of a dialog about `result`: what converting changes and the dependencies the conversion yields, or why it
    * fails.
    */
  def report(result: PipelineResult[ConvertedState], texts: EvaStateDialogTexts, human: HumanLanguage): Seq[Element] = {
    val found = changes(result, texts.message)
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
      texts.message(failure.message))))
  }

  /** A dialog (`role="alertdialog"`, labelled by its title) about `conversion` (its [[report]], or that it is analysed
    * while `None`), whose first action, labelled `convert`, writes it once it succeeded (`onConvert`), followed by
    * `actions`.
    */
  def dialog(title: String, description: String, conversion: Option[PipelineResult[ConvertedState]], texts: EvaStateDialogTexts,
      human: HumanLanguage, convert: String, onConvert: PipelineResult[ConvertedState] => Unit, actions: Element*): Element =
    framed(title, description, conversion.fold(Seq[Modifier[HtmlElement]](p(texts.analysing)))(report(_, texts, human)),
      button(typ := "button", cls := "eva-state-dialog__convert", convert,
        disabled := !conversion.exists(_.toOption.nonEmpty), onClick --> (_ => conversion.foreach(onConvert))) +: actions *)

  /** The frame of every state dialog: title, description, `body` and the `actions` in one line. */
  private def framed(title: String, description: String, body: Seq[Modifier[HtmlElement]], actions: Element*): Element = {
    val id = s"eva-state-dialog-${UUID.randomUUID()}"
    div(cls := "eva-state-dialog", role := "alertdialog", aria.labelledBy := s"$id-title", aria.describedBy := s"$id-description",
      strong(idAttr := s"$id-title", cls := "eva-state-dialog__title", title),
      p(idAttr := s"$id-description", description),
      body,
      div(cls := "eva-state-dialog__actions", actions))
  }

  /** The dialog about an answer written in `answerLanguage` while the workbook's programming language is `workbookLanguage`:
    * what converting it to that language does (`target`: every change, each quoting the `code` it changes, or why it is
    * blocked; analysed while pending), «Convert to …» (`convert`, unless blocked or pending) and «Choose … for the
    * workbook» (`keep`).
    */
  def languageDialog(answerLanguage: ProgrammingLanguage, workbookLanguage: ProgrammingLanguage, target: Loadable[Consequence],
      texts: EvaStateDialogTexts, conversionTexts: EvaConversionTexts, code: ConversionChange => Option[String],
      convert: () => Unit, keep: () => Unit): Element = {
    val answerName = LanguageProfile.displayName(answerLanguage)
    val workbookName = LanguageProfile.displayName(workbookLanguage)
    val body: Seq[Modifier[HtmlElement]] = target match {
      case Loadable.Pending => Seq(p(texts.analysing))
      case Loadable.Ready(Consequence.Changes(found)) =>
        Seq(strong(texts.changes), ul(cls := "eva-state-dialog__changes", conversionTexts.lines(found, code).map(li(_))))
      case Loadable.Ready(Consequence.Blocked(found)) => Seq(p(cls := "eva-state-dialog__failed", strong(texts.failed), ":"),
        ul(cls := "eva-state-dialog__changes", conversionTexts.errors(found).map(li(_))))
      case Loadable.Ready(Consequence.Unchanged) => Seq(p(cls := "eva-state-dialog__unchanged", texts.unchanged))
      case Loadable.Failed(_) => Nil
    }
    val convertible = target match {
      case Loadable.Pending | Loadable.Ready(_: Consequence.Blocked) => false
      case _ => true
    }
    framed(texts.languageTitle, texts.languageDescription.filledIn(Seq(answerName, workbookName)), body,
      button(typ := "button", cls := "eva-state-dialog__convert", texts.languageConvert.filledIn(Seq(workbookName)),
        disabled := !convertible, onClick --> (_ => convert())),
      button(typ := "button", cls := "eva-state-dialog__original", texts.languageKeep.filledIn(Seq(answerName)),
        onClick --> (_ => keep())))
  }

  /** The dialog about showing `module`, written in `moduleLanguage`, in another language: what converting it reports
    * (`conversion`, pending while `None`), «Convert and display» (`convert`) and either «Show in original language»
    * (`original`, a tab switch to its language) or, without one, «Cancel» (`cancel`).
    */
  def moduleDialog(module: String, moduleLanguage: ProgrammingLanguage, conversion: Option[PipelineResult[ConvertedState]],
      texts: EvaStateDialogTexts, human: HumanLanguage, convert: PipelineResult[ConvertedState] => Unit, original: Option[() => Unit],
      cancel: () => Unit): Element =
    dialog(texts.moduleTitle, texts.moduleDescription.filledIn(Seq(module, moduleLanguage.toString)),
      conversion, texts, human, texts.moduleConvert, convert,
      original.fold(button(typ := "button", cls := "eva-state-dialog__cancel", texts.moduleCancel, onClick --> (_ => cancel())))(show =>
        button(typ := "button", cls := "eva-state-dialog__original", texts.moduleOriginal, onClick --> (_ => show()))))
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
    case pseudo@PseudoProgrammingState(_: ConvertibleToProgrammingState.CodeEditorState, _) => Option.when(pseudo == opened)(pseudo)
    case pseudo: PseudoProgrammingState => Some(pseudo)
    case _ => None
  }.distinct

  /** The answer asked about and its conversion, `None` while it is computed. */
  private val conversion: Signal[Option[EvaStateDialogs.Asked[PseudoProgrammingState]]] = EvaStateDialogs.asking(asked)(_.converted)

  /** Writes the converted state while the answer is still `pseudo`. */
  private def convert(pseudo: PseudoProgrammingState, result: PipelineResult[ConvertedState]): Unit =
    if answer.now() == pseudo then result.toOption.foreach(converted => answer.set(converted.state))

  val element: Signal[Option[Element]] = conversion.combineWith(texts, human).map {
    case (None, _, _) => None
    case (Some(EvaStateDialogs.Asked(pseudo, result)), found, language) =>
      val description = pseudo.convertible match {
        case _: ConvertibleToProgrammingState.CodeEditorState => found.pseudoEditor
        case _ => found.pseudoLegacy
      }
      Some(EvaStateDialogs.dialog(found.pseudoTitle, description, result, found, language, found.convert, convert(pseudo, _)))
  }
}
