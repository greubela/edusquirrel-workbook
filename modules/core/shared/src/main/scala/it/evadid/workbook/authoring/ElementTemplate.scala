package it.evadid.workbook.authoring

import it.evadid.workbook.interactions.ItemFeedback
import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, Scala, SnapLanguage}
import it.evadid.core.datastructures.language.serialization.abstractions.LanguageMapEntry
import it.evadid.core.datastructures.language.{LanguageMapContent, LanguageMapContentId, LanguageScope}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.elements.display.{CollapsibleInstructionElement, ContentDisplay}
import it.evadid.workbook.elements.structure.{ExerciseContainer, WorkbookSection}
import it.evadid.workbook.abstractions.grading.AcceptedAnswer
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.basic.TextInteraction.TextCheck
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction.ChoiceOption
import it.evadid.workbook.interactions.programming.{ProgrammingEditorConfig, ProgrammingExercise}

import scala.util.Try

/** What the template dialog groups its templates by. */
enum TemplateCategory {
  case Structure, Display, Interaction
}

/** A kind of element the editor adds: its label and description are `workbookEditor/Template-<key>` and
  * `…-<key>Info`; `create` makes a new one with fresh ids and placeholder texts in every workbook language.
  */
final case class ElementTemplate(key: String, category: TemplateCategory,
    create: WorkbookDraft => (WorkbookElement, Set[LanguageMapEntry])) {

  /** Whether this template may be added to `parent`: boxes only directly into a section. */
  def allowedIn(parent: WorkbookElement): Boolean = WorkbookStructure.holdsList(parent) &&
    (key != ElementTemplate.BoxKey || parent.isInstanceOf[WorkbookSection])
}

object ElementTemplate {
  val BoxKey = "Box"

  private def text(draft: WorkbookDraft, id: LanguageMapContentId, placeholder: Placeholders.Placeholder) =
    Placeholders.texts(id, draft.languages.availableHumanLanguages, placeholder)

  /** The programming languages a new exercise offers: the workbook's, else Python. */
  def exerciseLanguages(draft: WorkbookDraft): Seq[ProgrammingLanguage] =
    draft.languages.availableProgrammingLanguages.filter(AuthoringField.ExerciseLanguages.contains) match {
      case Seq() => Seq(Python)
      case offered => offered
    }

  /** The offered templates, in the dialog's order. The first version covers display elements and programming
    * exercises; other element types load, move and keep their configuration.
    */
  val all: Seq[ElementTemplate] = Seq(
    ElementTemplate(BoxKey, TemplateCategory.Structure, draft => {
      val id = draft.newId("box")
      val title = draft.textId(s"$id-title")
      (ExerciseContainer(id, title, Nil), text(draft, title, Placeholders.BoxTitle))
    }),
    ElementTemplate("Collapsible", TemplateCategory.Structure, draft => {
      val id = draft.newId("help")
      val (title, body) = (draft.textId(s"$id-title"), draft.textId(s"$id-body"))
      (CollapsibleInstructionElement(id, title, body), text(draft, title, Placeholders.CollapsibleTitle) ++ text(draft, body, Placeholders.Text))
    }),
    ElementTemplate("Text", TemplateCategory.Display, draft => {
      val id = draft.newId("text")
      val content = draft.textId(id.text)
      (ContentDisplay(id, WorkbookContent(content)), text(draft, content, Placeholders.Text))
    }),
    ElementTemplate("Image", TemplateCategory.Display, draft => {
      val id = draft.newId("image")
      val content = draft.textId(id.text)
      (ContentDisplay(id, WorkbookContent(content)),
        Set(LanguageMapEntry(content, LanguageScope.AllLanguages, LanguageScope.AllLanguages, TextKind.Image.content(Placeholders.ImageAddress, None))))
    }),
    ElementTemplate("Code", TemplateCategory.Display, draft => {
      val id = draft.newId("code")
      val content = draft.textId(id.text)
      (ContentDisplay(id, WorkbookContent(content)), exerciseLanguages(draft).map(language =>
        LanguageMapEntry.code(content, LanguageScope.AllLanguages, LanguageMapContent.Code(language, AuthoringField.startProgram(language)))).toSet)
    }),
    ElementTemplate("Choice", TemplateCategory.Interaction, draft => {
      val id = draft.newId("choice")
      val question = draft.textId(s"$id-question")
      // The first option is right; the texts are named like those of options added later ([[AuthoringField.Parts]]).
      val options = Seq(1, 2).map(number => draft.textId(s"$id-option-$number"))
      (WorkbookContentChoiceInteraction.of(id, question, options, expected = Some(Seq(0))),
        text(draft, question, Placeholders.Question) ++ options.zipWithIndex.flatMap((option, index) => text(draft, option, Placeholders.answer(index + 1))))
    }),
    ElementTemplate("TextAnswer", TemplateCategory.Interaction, draft => {
      val languages = draft.languages
      // Accepted spellings are the same in every language: the placeholder in the workbook's default language, else its first.
      val accepted = languages.defaultHumanLanguage.orElse(languages.availableHumanLanguages.headOption).fold(Placeholders.Answer.english)(Placeholders.Answer.in)
      (TextInteraction(draft.newId("answer"), Some(TextCheck(AcceptedAnswer.spellings(accepted)))), Set.empty)
    }),
    ElementTemplate("Programming", TemplateCategory.Interaction, draft => {
      val id = draft.newId("program")
      val instruction = draft.textId(s"$id-task")
      val languages = exerciseLanguages(draft)
      val config = ProgrammingEditorConfig.allLibraries.copy(allowedLanguages = languages)
      val start = languages.find(language => language != SnapLanguage).getOrElse(Python)
      val program = ProgrammingState.fromRaw(AuthoringField.startProgram(start), start).updateDependencies(_ ++ config.allowedDependencies)
      (ProgrammingExercise(id, program, config, instructionText = Some(instruction)), text(draft, instruction, Placeholders.Instruction))
    })
  )
}

/** One setting of an element as the editor's settings column shows it, bound to the element: `set` returns the changed
  * element, or why the value is not allowed. Each kind has one control in the client.
  */
enum AuthoringField {
  /** A text of the workbook's language map: one value per workbook language, or one for all for an image. */
  case Text(key: String, id: LanguageMapContentId, kinds: Seq[TextKind])

  /** Code shown in a display, one program per programming language of the workbook. */
  case Code(key: String, id: LanguageMapContentId)

  /** A programming exercise's start program, as text in one language; `None` where it is no single text module (Snap
    * projects, several modules), which this version cannot edit.
    */
  case Program(key: String, program: Option[(ProgrammingLanguage, String)],
      set: (ProgrammingLanguage, String) => Either[WorkbookEditProblem, WorkbookElement])

  /** A setting on or off. With `warning`, changing it drops something, which the control warns of with
    * `workbookEditor/Field-<key>Warning`.
    */
  case Flag(key: String, value: Boolean, set: Boolean => Either[WorkbookEditProblem, WorkbookElement], warning: Boolean = false)

  /** Programming languages chosen among `offered`, at least one. */
  case Languages(key: String, value: Seq[ProgrammingLanguage], offered: Seq[ProgrammingLanguage],
      set: Seq[ProgrammingLanguage] => Either[WorkbookEditProblem, WorkbookElement])

  /** Lines of text the same in every language, one value each (a text's accepted answers); `None` where the values are
    * not all text (accepted numbers), which this version cannot edit.
    */
  case Lines(key: String, lines: Option[Seq[String]], set: Seq[String] => Either[WorkbookEditProblem, WorkbookElement])

  /** The parts of an element in order (a choice's options), each shown with its own fields. `add` appends a part with
    * placeholder texts, which it returns with the changed element; `remove` takes out the part at an index, `move`
    * moves it by a number of steps.
    */
  case Parts(key: String, parts: Seq[Seq[AuthoringField]],
      add: WorkbookDraft => Either[WorkbookEditProblem, (WorkbookElement, Set[LanguageMapEntry])],
      remove: Int => Either[WorkbookEditProblem, WorkbookElement],
      move: (Int, Int) => Either[WorkbookEditProblem, WorkbookElement])

  /** A text the element may have or not (an answer's explanation): `add` creates it with placeholder texts, which it
    * returns with the changed element, `remove` drops it from the element.
    */
  case OptionalText(key: String, id: Option[LanguageMapContentId], kinds: Seq[TextKind],
      add: WorkbookDraft => Either[WorkbookEditProblem, (WorkbookElement, Set[LanguageMapEntry])],
      remove: Either[WorkbookEditProblem, WorkbookElement])

  /** A remark on the element's settings, no control (a choice with no right option is not checked). */
  case Note(key: String)

  /** The label is `workbookEditor/Field-<key>`. */
  def key: String
}

object AuthoringField {
  /** The languages a programming exercise can offer in the editor. */
  val ExerciseLanguages: Seq[ProgrammingLanguage] = Seq(SnapLanguage, Python, Java, Scala)

  /** The program a new exercise or code display starts with. */
  def startProgram(language: ProgrammingLanguage): String = language match {
    case Java => "public class Main {\n    public static void main(String[] args) {\n        System.out.println(\"Hallo\");\n    }\n}\n"
    case Scala => "@main def main(): Unit = {\n    println(\"Hallo\")\n}\n"
    case _ => "print(\"Hallo\")\n"
  }

  private def attempt[T](make: => T): Either[WorkbookEditProblem, T] = Try(make).toEither.left.map(WorkbookEditProblem.failed)

  private val Written = Seq(TextKind.Plain, TextKind.Markdown)

  /** A new text of `draft` named after `stem`, with `placeholder` in every workbook language. */
  private def newText(draft: WorkbookDraft, stem: String, placeholder: Placeholders.Placeholder): (LanguageMapContentId, Set[LanguageMapEntry]) = {
    val id = draft.newTextId(stem)
    id -> Placeholders.texts(id, draft.languages.availableHumanLanguages, placeholder)
  }

  /** The order of `size` parts after the part at `index` moved by `steps`, kept within the list: the one rule of
    * moving a part ([[Parts]]).
    */
  def movedOrder(size: Int, index: Int, steps: Int): Seq[Int] = {
    val to = (index + steps).max(0).min(size - 1)
    (0 until size).filterNot(_ == index).patch(to, Seq(index), 0)
  }

  /** The author's hint cards of an element, shown one after another; `set` puts changed cards into the element. */
  private def hintCards(cards: Seq[LanguageMapContentId], stem: String,
      set: Seq[LanguageMapContentId] => Either[WorkbookEditProblem, WorkbookElement]): AuthoringField =
    Parts("HintCards", cards.map(card => Seq(Text("Hint", card, Written))),
      add = draft => {
        val (card, texts) = newText(draft, s"$stem-hint", Placeholders.Hint)
        set(cards :+ card).map(_ -> texts)
      },
      remove = index => set(cards.patch(index, Nil, 1)),
      move = (index, steps) => set(movedOrder(cards.size, index, steps).map(cards)))

  /** The settings of `element` (its id is edited apart); none for types this version does not edit. */
  def of(element: WorkbookElement, draft: WorkbookDraft): Seq[AuthoringField] = element match {
    case section: WorkbookSection => Seq(Text("Title", section.metadata.sectionTitle, Seq(TextKind.Plain)))
    case box: ExerciseContainer => Seq(Text("Title", box.containerTitle, Seq(TextKind.Plain)))
    case help: CollapsibleInstructionElement => Seq(
      Text("Title", help.titleLabel, Seq(TextKind.Plain)),
      Text("Body", help.bodyContent, Seq(TextKind.Plain, TextKind.Markdown)),
      Flag("InitiallyCollapsed", help.initiallyCollapsed, value => Right(help.copy(initiallyCollapsed = value))))
    case display: ContentDisplay => display.content match {
      case WorkbookContent.IdBasedContent(id) if draft.entries(id).exists(_.content.isInstanceOf[LanguageMapContent.Code]) =>
        Seq(Code("Code", id))
      case WorkbookContent.IdBasedContent(id) => Seq(Text("Content", id, Seq(TextKind.Plain, TextKind.Markdown, TextKind.Image)))
      case _ => Nil
    }
    case exercise: ProgrammingExercise =>
      val program = exercise.initProgram match {
        case text: ProgrammingStateTextBased if text.modules.size == 1 => Some(text.modules.head.format.kind.language -> text.modules.head.text)
        case _ => None
      }
      exercise.instructionText.map(Text("Task", _, Seq(TextKind.Plain, TextKind.Markdown))).toSeq ++ Seq(
        Program("StartProgram", program, (language, text) => attempt(exercise.copy(initProgram =
          ProgrammingState.fromRaw(text, language).updateDependencies(_ => exercise.initProgram.availableDependencies)))),
        Languages("Languages", exercise.editorConfig.allowedLanguages, ExerciseLanguages, languages =>
          if languages.isEmpty then Left(WorkbookEditProblem.NoProgrammingLanguage)
          else attempt(exercise.copy(editorConfig = exercise.editorConfig.copy(allowedLanguages = languages)))),
        Flag("ReadOnly", exercise.editorConfig.readOnly, value =>
          attempt(exercise.copy(editorConfig = exercise.editorConfig.copy(readOnly = value)))))
    case choice: WorkbookContentChoiceInteraction => choiceFields(choice)
    case answer: TextInteraction =>
      val accepted = answer.check.fold(Seq.empty[AcceptedAnswer])(_.accepted)
      val spellings = accepted.collect { case AcceptedAnswer.Spelling(text) => text }
      val stem = answer.elementId.text
      Seq(Lines("AcceptedAnswers", Option.when(spellings.size == accepted.size)(spellings), lines => {
        val written = lines.map(_.trim).filter(_.nonEmpty).distinct
        // No accepted answer leaves the text unchecked; an explanation belongs to the check.
        attempt(answer.copy(check = Option.when(written.nonEmpty)(TextCheck(AcceptedAnswer.spellings(written*), answer.check.flatMap(_.explanation)))))
      })) ++ answer.check.map(check => optionalText("Explanation", check.explanation, stem, Placeholders.Explanation,
        id => attempt(answer.copy(check = Some(check.copy(explanation = id)))))) :+
        hintCards(answer.hintCards, stem, cards => attempt(answer.copy(hintCards = cards)))
    case _ => Nil
  }

  /** The optional text `id`, `set` into its element; a new one is named after `stem` and `key`. */
  private def optionalText(key: String, id: Option[LanguageMapContentId], stem: String, placeholder: Placeholders.Placeholder,
      set: Option[LanguageMapContentId] => Either[WorkbookEditProblem, WorkbookElement]): AuthoringField =
    OptionalText(key, id, Written,
      add = draft => {
        val (added, texts) = newText(draft, s"$stem-${key.toLowerCase}", placeholder)
        set(Some(added)).map(_ -> texts)
      },
      remove = set(None))

  /** An item's two optional feedback texts, `set` into it; new ones named after `stem`. */
  private def feedbackFields(feedback: ItemFeedback, stem: String, set: ItemFeedback => Either[WorkbookEditProblem, WorkbookElement]): Seq[AuthoringField] = Seq(
    optionalText("WrongFeedback", feedback.wrongFeedback, stem, Placeholders.WrongFeedback, id => set(feedback.copy(wrongFeedback = id))),
    optionalText("RightFeedback", feedback.explanation, stem, Placeholders.RightFeedback, id => set(feedback.copy(explanation = id))))

  /** A choice's settings. Marking options right sets its `expected` like an assignment's: none marked leaves it
    * ungraded. A single choice keeps one right option; making a choice single keeps only the first right option, which
    * its flag warns of. An option's feedback ([[feedbackFields]]) belongs to it and moves with it; hint
    * cards are a list of texts.
    */
  private def choiceFields(choice: WorkbookContentChoiceInteraction): Seq[AuthoringField] = {
    val right = choice.expected.getOrElse(Nil)

    /** The choice with `options`, of which `marked` (indices) are right. */
    def changed(options: Seq[ChoiceOption], marked: Seq[Int], multiple: Boolean = choice.multiple): Either[WorkbookEditProblem, WorkbookElement] =
      if options.isEmpty then Left(WorkbookEditProblem.NoOption)
      else attempt(choice.copy(options = options, multiple = multiple, expected = Option.when(marked.nonEmpty)(marked.sorted)))

    /** The options in `order` (indices of the present ones), each keeping whether it is right. */
    def reordered(order: Seq[Int]): Either[WorkbookEditProblem, WorkbookElement] =
      changed(order.map(choice.options), order.zipWithIndex.collect { case (old, now) if right.contains(old) => now })

    val stem = choice.elementId.text

    val parts = choice.options.zipWithIndex.map { (option, index) =>
      val label = option.content match {
        case WorkbookContent.IdBasedContent(id) => Seq(Text("Option", id, Written))
        case _ => Nil
      }
      // In a single choice, marking an option right marks the others wrong.
      label :+ Flag("Correct", right.contains(index), isRight => changed(choice.options,
        if !isRight then right.filterNot(_ == index) else if choice.multiple then (right :+ index).distinct else Seq(index))) :++
        feedbackFields(option.feedback, stem, feedback => changed(choice.options.updated(index, option.copy(feedback = feedback)), right))
    }
    Seq(
      Text("Question", choice.instruction, Written),
      Flag("Multiple", choice.multiple, multiple => changed(choice.options, if multiple then right else right.sorted.take(1), multiple),
        warning = choice.multiple && right.size > 1),
      Parts("Options", parts,
        add = draft => {
          val (id, texts) = newText(draft, s"$stem-option", Placeholders.answer(choice.options.size + 1))
          changed(choice.options :+ ChoiceOption(WorkbookContent(id)), right).map(_ -> texts)
        },
        remove = index => reordered(choice.options.indices.filterNot(_ == index)),
        move = (index, steps) => reordered(movedOrder(choice.options.size, index, steps)))) ++ Option.when(right.isEmpty)(Note("Ungraded")) :+
      hintCards(choice.hintCards, stem, cards => attempt(choice.copy(hintCards = cards)))
  }
}
