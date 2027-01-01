package it.evadid.workbook.interactions.gpt.chat

import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageTexts}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.abstractions.{FeedbackEntity, InteractionFormat, PlainAnswer, StateReference, WorkbookInteractionElement}
import it.evadid.workbook.abstractions.feedback.{FeedbackOutcome, FeedbackRecord}
import it.evadid.workbook.abstractions.scaffolding.{AdditionalInfoLlmScaffolding, Hint, HintRequest}
import it.evadid.workbook.history.{AnswerNavigation, InteractionHistory}
import it.evadid.workbook.model.InteractionEntry
import it.evadid.workbook.reports.{GradedPart, GradingSummary, GradingTexts}
import it.evadid.workbook.sync.UpdateImportance

import java.time.Instant

/** One entry of a task's chat: when it happened (`None` for what the task itself says, shown as „Aufgabe“), who speaks
  * ([[ChatParticipant]], by [[SenderRole]]), what it is ([[ChatEntry.Kind]]) and who may see it ([[ChatEntry.Audience]]).
  */
final case class ChatEntry(time: Option[Instant], author: ChatParticipant, kind: ChatEntry.Kind, audience: ChatEntry.Audience)

object ChatEntry {
  /** Who sees an entry: learners see `Learner` entries; `Teacher` entries only show in the teacher mode with every
    * message shown. The LLM reads both.
    */
  enum Audience {
    case Learner, Teacher
  }

  enum Kind {
    /** The LLM's system instruction of a scaffolder. */
    case Instruction(text: String)
    /** The task as the LLM reads it. */
    case Task(text: WorkbookContent)
    /** The author's didactic comment for the LLM ([[it.evadid.workbook.interactions.basic.TextInteraction.ContentForLlmInteraction]]). */
    case TeacherNote(text: WorkbookContent)
    /** An example answer and the response the author expects for it. */
    case Example(answer: WorkbookContent, response: WorkbookContent)
    /** The answer the learner started from, such as a programming exercise's starting program. */
    case Template(text: WorkbookContent)
    /** The task's sample solution. */
    case SampleSolution(text: WorkbookContent)
    /** The languages the chat continues in: the learner's (of the replies, or of the page) and the program's. */
    case Language(human: Option[HumanLanguage], programming: Option[ProgrammingLanguage])
    /** An answer the following entries are about: its `step` among the written answers (0-based, of `steps`) where it is
      * one, its plain text where its format has one and how the task shows it
      * ([[it.evadid.workbook.abstractions.WorkbookInteractionElement.answerContent]]), where its content is held.
      */
    case State(reference: StateReference, step: Option[Int], steps: Int, answer: Option[PlainAnswer], shown: Seq[WorkbookContent])
    /** The recorded results of the answer last shown. */
    case Grading(summary: GradingSummary)
    /** A hint of a scaffolder that is not the LLM's chat, such as a hint card. */
    case Hint(text: LanguageMap[HumanLanguage])
    /** The learner's question. */
    case Question(text: String)
    /** The LLM's reply, with what it answered before the scaffolder took the reply from it, where kept. */
    case Reply(text: LanguageMap[HumanLanguage], raw: Option[MessengerModel])
  }
}

/** A task's chat, oldest first: what the task says for the LLM, then what happened to the task (answers, results, hints,
  * questions and replies), derived from its history and never stored itself ([[TaskChat.of]]).
  */
/** What a task says for the LLM of its chat: the task, the author's notes and example answers with their expected
  * responses, the answer the learner starts from and a sample solution. Learners see none of it.
  */
final case class TaskBriefing(task: WorkbookContent, notes: Seq[WorkbookContent] = Nil,
    examples: Seq[(WorkbookContent, WorkbookContent)] = Nil, template: Option[WorkbookContent] = None,
    solution: Option[WorkbookContent] = None) derives upickle.default.ReadWriter {
  /** The chat's first entries, after the LLM's system `instruction`. */
  def preface(instruction: String): Seq[ChatEntry] = {
    def entry(kind: ChatEntry.Kind, author: ChatParticipant) = ChatEntry(None, author, kind, ChatEntry.Audience.Teacher)

    Seq(entry(ChatEntry.Kind.Instruction(instruction), TaskChat.pWorkbook), entry(ChatEntry.Kind.Task(task), TaskChat.pTeacher)) ++
      notes.map(note => entry(ChatEntry.Kind.TeacherNote(note), TaskChat.pTeacher)) ++
      examples.map((answer, response) => entry(ChatEntry.Kind.Example(answer, response), TaskChat.pTeacher)) ++
      template.map(text => entry(ChatEntry.Kind.Template(text), TaskChat.pTeacher)) ++
      solution.map(text => entry(ChatEntry.Kind.SampleSolution(text), TaskChat.pTeacher))
  }
}

final case class TaskChat(entries: Seq[ChatEntry]) {
  /** Whether every required test passed for the answer the chat ends with: its last results come after its last answer. */
  def allTestsPassed: Boolean =
    entries.reverseIterator.collectFirst {
      case ChatEntry(_, _, ChatEntry.Kind.Grading(summary), _) => Some(summary.status.passed)
      case ChatEntry(_, _, _: ChatEntry.Kind.State, _) => None
    }.flatten.contains(true)

  /** The entries learners see. */
  def forLearner: TaskChat = TaskChat(entries.filter(_.audience == ChatEntry.Audience.Learner))

  /** The chat as plain text messages, as the LLM reads it: every entry, in the language of `texts`. */
  def toMessengerModel(texts: LanguageTexts): MessengerModel =
    MessengerModel(entries.flatMap(entry => TaskChat.plain(entry, texts).map(Message(_, entry.author,
      entry.time.getOrElse(Instant.EPOCH)))))
}

object TaskChat {
  val pLearner: ChatParticipant = MessengerModel.pFallbackStudent
  val pTutor: ChatParticipant = MessengerModel.pAgent
  val pTeacher: ChatParticipant = MessengerModel.pTeacher
  val pWorkbook: ChatParticipant = MessengerModel.pWorkbook

  /** The chat of `part` with the `history` of its answer: its scaffolders' preface, then in time order every recorded hint and
    * result, each after the answer it is about where that differs from the answer shown last, and the languages where
    * they changed; last the `current` answer and `language`, where the chat does not end with them.
    */
  def of[F <: InteractionFormat](part: GradedPart[F], history: InteractionHistory[F],
      current: InteractionFormat.State[F], language: HumanLanguage, now: Instant): TaskChat = {
    val interaction = part.interaction
    val format = interaction.interactionFormat
    val graders = part.graders
    // The default answer is known also where the history holds answers of its own, such as a hint on the starting program.
    val values = (InteractionEntry.defaultEvent(interaction) +: history.answerEvents.toSeq).sortBy(_.timestamp)
      .map(event => history.stateOf(event) -> event).toMap
    val navigation = AnswerNavigation.of(history, history.metadata.values, interaction.defaultValue)
    val steps = navigation.steps.flatMap(step => history.metadata.get(step.eventId).flatMap(_.reference))

    def state(reference: StateReference, time: Option[Instant], value: Option[InteractionFormat.State[F]]): ChatEntry =
      ChatEntry(time, pWorkbook, ChatEntry.Kind.State(reference, Option(steps.lastIndexOf(reference)).filter(_ >= 0), steps.size,
        value.flatMap(InteractionFormat.plainText(format, _)), value.toSeq.flatMap(interaction.answerContent)), ChatEntry.Audience.Learner)

    // What happened, each at its time with the answer it is about.
    val hints = history.taskHints.flatMap(record => record.outcome match {
      case FeedbackOutcome.Completed(hint) => Some((record.time, record.state, hintEntries(record, hint)))
      case _ => None
    })
    val gradings = history.gradingRecords.toSeq.flatMap { (reference, records) =>
      values.get(reference).zip(records.values.map(_.time).maxOption).map((event, time) => (time, reference,
        Seq(ChatEntry(Some(time), pWorkbook,
          ChatEntry.Kind.Grading(GradingSummary(graders, history.gradingForState(graders, event.newState))), ChatEntry.Audience.Learner))))
    }
    val happened = (hints ++ gradings).sortBy(_._1)

    final case class Shown(entries: Vector[ChatEntry], answer: Option[StateReference], languages: ChatEntry.Kind.Language)

    def languages(reference: StateReference, entries: Seq[ChatEntry], fallback: HumanLanguage): ChatEntry.Kind.Language = new ChatEntry.Kind.Language(
      Some(entries.collectFirst { case ChatEntry(_, _, ChatEntry.Kind.Reply(text, _), _) => text.availableLanguages }.flatMap(_.headOption)
        .getOrElse(fallback)),
      values.get(reference).flatMap(event => InteractionFormat.plainText(format, event.newState)).flatMap(_.language))

    def show(shown: Shown, time: Instant, reference: StateReference, entries: Seq[ChatEntry], spoken: HumanLanguage): Shown = {
      val value = values.get(reference).map(_.newState).orElse(Option.when(reference == history.referenceOf(current))(current))
      // The exercise's default answer was never written, so it has no time ([[InteractionEntry.defaultEvent]]).
      val written = values.get(reference).fold(Some(time))(event => Option.when(event.updateImportance != UpdateImportance.DEFAULT)(event.timestamp))
      val answer = Option.when(!shown.answer.contains(reference))(state(reference, written, value))
      val spokenIn = languages(reference, entries, shown.languages.human.getOrElse(spoken))
      val language = Option.when(spokenIn != shown.languages)(ChatEntry(Some(time), pWorkbook, spokenIn, ChatEntry.Audience.Learner))
      Shown(shown.entries ++ answer ++ language ++ entries, Some(reference), spokenIn)
    }

    val start = Shown(part.scaffolders.flatMap(_.chatPreface).toVector, None, new ChatEntry.Kind.Language(None, None))
    val past = happened.foldLeft(start)((shown, event) => show(shown, event._1, event._2, event._3, language))
    TaskChat(show(past, now, history.referenceOf(current), Nil, language).entries)
  }

  /** The entries of a recorded hint: a question and the LLM's reply, or another scaffolder's hint. */
  private def hintEntries(record: FeedbackRecord[?], hint: Hint[?]): Seq[ChatEntry] = {
    val question = hint.request match {
      case HintRequest.Question(text) => Some(ChatEntry(Some(record.time), pLearner, ChatEntry.Kind.Question(text), ChatEntry.Audience.Learner))
      case HintRequest.OfAnswer => None
    }
    val raw = hint.data.collect { case info: AdditionalInfoLlmScaffolding => info.completeHistory }.filter(_.messages.nonEmpty)
    val said = if hint.author == FeedbackEntity.LlmEntity then ChatEntry(Some(record.time), pTutor, ChatEntry.Kind.Reply(hint.text, raw), ChatEntry.Audience.Learner)
    else ChatEntry(Some(record.time), pWorkbook, ChatEntry.Kind.Hint(hint.text), ChatEntry.Audience.Learner)
    question.toSeq :+ said
  }

  /** An entry as the LLM reads it; `None` for an entry that says nothing to it. */
  private def plain(entry: ChatEntry, texts: LanguageTexts): Option[String] = {
    val language = texts.human

    def in(map: LanguageMap[HumanLanguage]) = map.contentIn(language).orElse(map.availableLanguages.headOption.flatMap(map.contentIn)).map(_.asString)

    entry.kind match {
      case ChatEntry.Kind.Instruction(_) => None // the system prompt of the request
      case ChatEntry.Kind.Task(text) => Some("The task: " + text.text(texts))
      case ChatEntry.Kind.TeacherNote(text) => Some("Teacher's note for the tutor: " + text.text(texts))
      case ChatEntry.Kind.Example(answer, response) => Some(s"Example answer: ${answer.text(texts)}\nExpected response: ${response.text(texts)}")
      case ChatEntry.Kind.Template(text) => Some("The answer the learner started from; what the task does not ask to change stays as given:\n" + text.text(texts))
      case ChatEntry.Kind.SampleSolution(text) => Some("Sample solution (never reveal it): " + text.text(texts))
      case ChatEntry.Kind.Language(human, programming) =>
        Some(("Learner's language: " + human.fold("unknown")(_.name)) + programming.fold("")(value => "; programming language: " + value.name))
      case ChatEntry.Kind.State(_, step, steps, answer, _) =>
        val position = step.fold("")(index => s" (answer ${index + 1} of $steps)")
        Some(s"The learner's answer$position:\n" + answer.fold("(not available)")(_.text))
      case ChatEntry.Kind.Grading(summary) =>
        val tests = summary.entries.map { test =>
          val feedback = GradingTexts.feedback(test).map(text => ": " + text.in(texts)).getOrElse("")
          s"- ${texts.message(GradingTexts.title(summary, test))} (${if test.hidden then "hidden" else "public"}): ${test.group}$feedback"
        }
        Some(("Automatic tests of this answer:" +: tests).mkString("\n"))
      case ChatEntry.Kind.Hint(hint) => in(hint).map("Hint shown to the learner: " + _)
      case ChatEntry.Kind.Question(question) => Some(question)
      case ChatEntry.Kind.Reply(reply, _) => in(reply)
    }
  }
}
