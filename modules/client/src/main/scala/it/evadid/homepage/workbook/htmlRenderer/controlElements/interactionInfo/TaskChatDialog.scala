package it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.{LanguageMap, LanguageTexts}
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.util.time.InfoUtil
import it.evadid.homepage.webElements.basic.{ModalDialog, UiIcon}
import it.evadid.homepage.workbook.htmlRenderer.controlElements.interactionInfo.FeedbackPresentation.*
import it.evadid.workbook.abstractions.{InteractionFormat, ScaffolderReference, WorkbookLabel}
import it.evadid.workbook.abstractions.feedback.FeedbackOutcome
import it.evadid.workbook.abstractions.scaffolding.HintRequest
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.interactions.gpt.chat.{ChatEntry, SenderRole, TaskChat}

import java.time.Instant
import java.time.format.DateTimeFormatter
import scala.concurrent.ExecutionContext
import scala.util.{Random, Success}

/** The task's chat with the LLM of `source`, a scaffolder that answers questions ([[InteractionFeedbackView.chats]]),
  * opened by "KI fragen": a modal dialog ([[ModalDialog]]) showing the task's chat ([[TaskChat]]) as bubbles of the learner,
  * the AI tutor and the teacher, and the workbook's events (answers, results, hints, languages) as cards between them.
  * Learners see the entries meant for them; in the teacher mode a switch shows every entry, the LLM's instruction, the
  * author's notes and the sample solution among them, dashed. Below, a question is sent, or a hint on the current answer
  * asked for. Requests wait in the dialog until their reply is in the chat; a failed one can be asked again. The
  * scaffolder asks them one after another ([[it.evadid.workbook.control.FeedbackControl]]).
  */
private[interactionInfo] object TaskChatDialog {
  /** A request of this dialog without its reply in the chat: waiting, or `failed`. */
  private final case class Asked(id: Int, request: HintRequest, at: Instant, failed: Boolean)

  private val clock = DateTimeFormatter.ofPattern("HH:mm")

  def apply[F <: InteractionFormat](view: InteractionFeedbackView[F], source: ScaffolderReference, close: () => Unit): Element = {
    given ExecutionContext = ExecutionContext.global

    val asked = Var(Seq.empty[Asked])
    val question = Var("")
    val everything = Var(false)
    val titleId = s"task-chat-${Random.nextInt(Int.MaxValue)}"
    val shownAll = view.teacherMode.combineWith(everything.signal).map(_ && _).distinct

    def send(request: HintRequest, id: Int = Random.nextInt(Int.MaxValue)): Unit = {
      asked.update(current => current.filterNot(_.id == id) :+ Asked(id, request, Instant.now(), failed = false))
      view.ask(source, request).onComplete { outcome =>
        val replied = outcome match {
          case Success(record) => record.outcome match {
            case FeedbackOutcome.Completed(_) => true
            case _ => false
          }
          case _ => false
        }
        asked.update(current => if replied then current.filterNot(_.id == id) else current.map(entry => if entry.id == id then entry.copy(failed = true) else entry))
      }
    }

    def sendQuestion(): Unit = {
      val text = question.now().trim
      if text.nonEmpty then {
        question.set("")
        send(HintRequest.Question(text))
      }
    }

    val entries = view.chat.combineWith(shownAll).map((chat, all) => if all then chat.entries else chat.forLearner.entries)

    dialogTag(cls := "modal-dialog task-chat", aria.labelledBy := titleId, ModalDialog.whileMounted(close),
      div(cls := "task-chat__head",
        h2(idAttr := titleId, cls := "modal-dialog__title", child.text <-- view.label(WorkbookLabel.InteractionRow("AskAi"))),
        child.maybe <-- view.teacherMode.map(Option.when(_)(L.label(cls := "task-chat__switch",
          input(typ := "checkbox", controlled(checked <-- everything.signal, onInput.mapToChecked --> everything.writer)),
          span(child.text <-- view.label(WorkbookLabel.TaskChat("AllMessages")))))),
        button(typ := "button", cls := "modal-dialog__close", UiIcon.Close.element,
          title <-- view.label(WorkbookLabel.TaskChat("Close")), aria.label <-- view.label(WorkbookLabel.TaskChat("Close")), onClick --> (_ => close()))),
      div(cls := "task-chat__history", role := "log", aria.live := "polite",
        onMountCallback(context => scrollToEnd(context.thisNode.ref)),
        children <-- entries.combineWith(view.texts, view.languageSelection.map(_ => ())).map { (shown, texts, _) =>
          val now = shown.lastOption
          shown.map(entry => this.entry(view, entry, texts, now.contains(entry) && entry.kind.isInstanceOf[ChatEntry.Kind.State]))
        },
        children <-- asked.signal.map(_.flatMap(pending(view, _, retry = (request, id) => send(request, id))))
          .combineWith(view.texts).map((elements, _) => elements),
        // Keeps the newest message in view.
        inContext(thisNode => asked.signal.changes.combineWith(entries.changes).delay(0) --> (_ => scrollToEnd(thisNode.ref)))),
      div(cls := "task-chat__compose",
        textArea(cls := "task-chat__question", rows := 2, autoFocus := true, placeholder <-- view.label(WorkbookLabel.TaskChat("Placeholder")),
          aria.label <-- view.label(WorkbookLabel.TaskChat("Placeholder")), controlled(value <-- question.signal, onInput.mapToValue --> question.writer),
          onKeyDown.filter(event => event.key == "Enter" && !event.shiftKey).preventDefault --> (_ => sendQuestion())),
        div(cls := "task-chat__actions",
          L.button(typ := "button", cls := "feedback-action", child.text <-- view.label(WorkbookLabel.TaskChat("HintNow")),
            onClick --> (_ => send(HintRequest.OfAnswer))),
          L.button(typ := "button", cls := "feedback-action feedback-action--primary", disabled <-- question.signal.map(_.trim.isEmpty),
            UiIcon.Run.element, span(child.text <-- view.label(WorkbookLabel.TaskChat("Send"))), onClick --> (_ => sendQuestion())))))
  }

  private def scrollToEnd(element: org.scalajs.dom.html.Element): Unit = element.scrollTop = element.scrollHeight

  private def time(at: Option[Instant], view: InteractionFeedbackView[?]): Modifier[HtmlElement] =
    at.fold[Modifier[HtmlElement]](child.text <-- view.label(WorkbookLabel.TaskChat("FromTask")))(instant => InfoUtil.localDateTime(instant).format(clock))

  private def text(map: LanguageMap[HumanLanguage], texts: LanguageTexts): String =
    map.contentIn(texts.human).orElse(map.availableLanguages.headOption.flatMap(map.contentIn)).fold("")(_.asString)

  /** One entry: a bubble of a person, or a card of the workbook; dashed where only the teacher sees it. */
  private def entry(view: InteractionFeedbackView[?], entry: ChatEntry, texts: LanguageTexts, current: Boolean): Element = {
    val hidden = entry.audience == ChatEntry.Audience.Teacher

    def content(value: WorkbookContent): Element = value.codeLanguage.fold(p(cls := "task-chat__text", value.text(texts)))(_ =>
      pre(cls := "task-chat__code", value.text(texts)))

    entry.kind match {
      case ChatEntry.Kind.Question(asked) => bubble(view, entry.author.role, Some(entry.time), hidden, None, p(cls := "task-chat__text", asked))
      case ChatEntry.Kind.Reply(reply, _) => bubble(view, entry.author.role, Some(entry.time), hidden, None, p(cls := "task-chat__text", text(reply, texts)))
      case ChatEntry.Kind.TeacherNote(note) => bubble(view, SenderRole.TEACHER, Some(entry.time), hidden, Some(WorkbookLabel.TaskChat("TeacherNote")), content(note))
      case ChatEntry.Kind.Instruction(instruction) => card(view, UiIcon.Info, WorkbookLabel.TaskChat("Instruction"), entry.time, hidden, p(cls := "task-chat__text task-chat__text--quiet", instruction))
      case ChatEntry.Kind.Task(task) => card(view, UiIcon.Info, WorkbookLabel.TaskChat("Task"), entry.time, hidden, content(task))
      case ChatEntry.Kind.Example(answer, response) => card(view, UiIcon.Info, WorkbookLabel.TaskChat("Example"), entry.time, hidden,
        blockQuote(cls := "task-chat__quote", answer.text(texts)), content(response))
      case ChatEntry.Kind.Template(template) => card(view, UiIcon.Info, WorkbookLabel.TaskChat("Template"), entry.time, hidden, content(template))
      case ChatEntry.Kind.SampleSolution(solution) => card(view, UiIcon.Info, WorkbookLabel.TaskChat("SampleSolution"), entry.time, hidden, content(solution))
      case ChatEntry.Kind.Language(human, programming) =>
        card(view, UiIcon.Info, WorkbookLabel.TaskChat("Language"), entry.time, hidden, span(cls := "task-chat__text",
          (human.map(_.localeCode.toUpperCase) ++ programming.map(_.name)).mkString(" · ")))
      case ChatEntry.Kind.State(_, step, steps, answer) =>
        val name = if current then WorkbookLabel.TaskChat("CurrentAnswer") else WorkbookLabel.TaskChat("Answer")
        card(view, UiIcon.HistoryBack, name, entry.time, hidden,
          answer.map(plain => if plain.language.isDefined then pre(cls := "task-chat__code", plain.text) else blockQuote(cls := "task-chat__quote", plain.text)),
          step.map(index => span(cls := "task-chat__note", child.text <-- view.label(WorkbookLabel.TaskChat("Step")).map(_.filledIn(Seq((index + 1).toString, steps.toString))))))
      case ChatEntry.Kind.Grading(summary) =>
        val required = summary.required
        card(view, summary.tone.icon, WorkbookLabel.TaskChat("Checked"), entry.time, hidden,
          span(cls := "task-chat__dots", summary.entries.map(test => span(cls := s"task-chat__dot feedback-status--${test.tone.css}"))),
          span(cls := "task-chat__text", child.text <-- view.label(WorkbookLabel.InteractionRow("RequiredScore"))
            .map(_.filledIn(Seq(required.correct.toString, required.total.toString)))))
      case ChatEntry.Kind.Hint(hint) => card(view, UiIcon.FeedbackHint, WorkbookLabel.TaskChat("Hint"), entry.time, hidden, p(cls := "task-chat__text", text(hint, texts)))
    }
  }

  /** A request still without its reply: the question, then the tutor at work, or why it failed with a retry. */
  private def pending(view: InteractionFeedbackView[?], asked: Asked, retry: (HintRequest, Int) => Unit): Seq[Element] = {
    val question = asked.request match {
      case HintRequest.Question(text) => Some(bubble(view, SenderRole.USER, Some(Some(asked.at)), hidden = false, None, p(cls := "task-chat__text", text)))
      case HintRequest.OfAnswer => None
    }
    val state =
      if asked.failed then bubble(view, SenderRole.AGENT, None, hidden = false, None,
        p(cls := "task-chat__text task-chat__text--error", child.text <-- view.label(WorkbookLabel.TaskChat("Failed"))),
        L.button(typ := "button", cls := "feedback-action", child.text <-- view.label(WorkbookLabel.TaskChat("Retry")), onClick --> (_ => retry(asked.request, asked.id))))
      else bubble(view, SenderRole.AGENT, None, hidden = false, None,
        p(cls := "task-chat__text task-chat__text--quiet", role := "status", child.text <-- view.label(WorkbookLabel.TaskChat("Answering"))))
    question.toSeq :+ state
  }

  /** A person's bubble: avatar, name (with the AI badge for the tutor), text and time; the learner's on the right. */
  private def bubble(view: InteractionFeedbackView[?], role: SenderRole, at: Option[Option[Instant]], hidden: Boolean,
      note: Option[it.evadid.core.datastructures.language.LanguageMapContentId], body: Modifier[HtmlElement]*): Element = {
    val (initials, name) = role match {
      case SenderRole.USER => (WorkbookLabel.TaskChat("Learner"), WorkbookLabel.TaskChat("LearnerName"))
      case SenderRole.AGENT => (WorkbookLabel.TaskChat("Tutor"), WorkbookLabel.TaskChat("TutorName"))
      case SenderRole.TEACHER => (WorkbookLabel.TaskChat("Teacher"), WorkbookLabel.TaskChat("TeacherName"))
      case SenderRole.SYSTEM => (WorkbookLabel.TaskChat("Workbook"), WorkbookLabel.TaskChat("WorkbookName"))
    }
    div(cls := s"task-chat__message task-chat__message--$role", cls("task-chat__message--hidden") := hidden,
      span(cls := "task-chat__avatar", aria.hidden := true, child.text <-- view.label(initials)),
      div(cls := "task-chat__bubble",
        div(cls := "task-chat__author", span(child.text <-- view.label(name)),
          Option.when(role == SenderRole.AGENT)(span(cls := "ai-badge", child.text <-- view.label(WorkbookLabel.FeedbackPanel("AiBadge")))),
          note.map(id => span(cls := "task-chat__kind", child.text <-- view.label(id))),
          Option.when(hidden)(teacherOnly(view))),
        body,
        at.map(instant => span(cls := "task-chat__time", time(instant, view)))))
  }

  /** A card of the workbook in the middle: icon, title, time and what it shows. */
  private def card(view: InteractionFeedbackView[?], icon: UiIcon, title: it.evadid.core.datastructures.language.LanguageMapContentId,
      at: Option[Instant], hidden: Boolean, body: Modifier[HtmlElement]*): Element =
    div(cls := "task-chat__event", cls("task-chat__message--hidden") := hidden,
      div(cls := "task-chat__event-head", icon.element, strong(child.text <-- view.label(title)),
        Option.when(hidden)(teacherOnly(view)), span(cls := "task-chat__time", time(at, view))),
      div(cls := "task-chat__event-body", body))

  private def teacherOnly(view: InteractionFeedbackView[?]): Element =
    span(cls := "task-chat__audience", child.text <-- view.label(WorkbookLabel.TaskChat("TeacherOnly")))
}
