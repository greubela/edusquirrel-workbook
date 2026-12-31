package it.evadid.workbook.authoring

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.core.datastructures.language.serialization.abstractions.LanguageMapEntry
import it.evadid.core.datastructures.language.{LanguageMapContent, LanguageMapContentId, LanguageScope}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.elements.display.{CollapsibleInstructionElement, ContentDisplay}
import it.evadid.workbook.elements.structure.{ExerciseContainer, WorkbookSection}
import it.evadid.workbook.abstractions.FeedbackRunningBehavior
import it.evadid.workbook.abstractions.grading.AcceptedAnswer
import it.evadid.workbook.interactions.basic.TextInteraction
import it.evadid.workbook.interactions.basic.TextInteraction.TextCheck
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction.{ChoiceConfig, ChoiceOptionWorkbookContent, GradingForChoice}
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
      val options = Seq(true, false).zipWithIndex.map((correct, index) => draft.textId(s"$id-option-${index + 1}") -> correct)
      (WorkbookContentChoiceInteraction(id, ChoiceConfig(question, Some(false), FeedbackRunningBehavior.RUN_ONLY_MANUALLY),
        options.map((option, correct) => ChoiceOptionWorkbookContent(WorkbookContent(option), Some(GradingForChoice.whether(correct))))),
        text(draft, question, Placeholders.Question) ++ options.zipWithIndex.flatMap((option, index) => text(draft, option._1, Placeholders.answer(index + 1))))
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
      val start = languages.find(language => language == Python || language == Java).getOrElse(Python)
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

  case Flag(key: String, value: Boolean, set: Boolean => Either[WorkbookEditProblem, WorkbookElement])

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

  /** The label is `workbookEditor/Field-<key>`. */
  def key: String
}

object AuthoringField {
  /** The languages a programming exercise can offer in the editor. */
  val ExerciseLanguages: Seq[ProgrammingLanguage] = Seq(SnapLanguage, Python, Java)

  /** The program a new exercise or code display starts with. */
  def startProgram(language: ProgrammingLanguage): String = language match {
    case Java => "public class Main {\n    public static void main(String[] args) {\n        System.out.println(\"Hallo\");\n    }\n}\n"
    case _ => "print(\"Hallo\")\n"
  }

  private def attempt[T](make: => T): Either[WorkbookEditProblem, T] = Try(make).toEither.left.map(WorkbookEditProblem.failed)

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
      Lines("AcceptedAnswers", Option.when(spellings.size == accepted.size)(spellings), lines => {
        val written = lines.map(_.trim).filter(_.nonEmpty).distinct
        // No accepted answer leaves the text unchecked; an explanation belongs to the check.
        attempt(answer.copy(check = Option.when(written.nonEmpty)(TextCheck(AcceptedAnswer.spellings(written*), answer.check.flatMap(_.explanation)))))
      }) +: answer.check.flatMap(_.explanation).map(Text("Explanation", _, Seq(TextKind.Plain, TextKind.Markdown))).toSeq
    case _ => Nil
  }

  /** A choice's settings. Its options are graded all or none (a choice from a catalogue workbook may be a survey); a
    * graded option is right or wrong with the general feedback ([[GradingForChoice.whether]]). Explanations and hint
    * cards are kept, not edited: explanations move with their options.
    */
  private def choiceFields(choice: WorkbookContentChoiceInteraction): Seq[AuthoringField] = {
    val multiple = choice.config.multiple

    /** The one rule of a choice's options in the editor: at least one; a graded choice has a right option, a single
      * choice only one (as [[it.evadid.workbook.content.WorkbookFactory]] builds them).
      */
    def checked(options: Seq[ChoiceOptionWorkbookContent], asMultiple: Boolean): Either[WorkbookEditProblem, Seq[ChoiceOptionWorkbookContent]] = {
      val graded = options.exists(_.gradingForChoice.isDefined)
      val right = options.count(_.isCorrect)
      if options.isEmpty then Left(WorkbookEditProblem.NoOption)
      else if graded && right == 0 then Left(WorkbookEditProblem.NoCorrectOption)
      else if graded && !asMultiple && right > 1 then Left(WorkbookEditProblem.SeveralCorrectOptions)
      else Right(options)
    }

    /** The options in `order` (indices of the present ones), the explanations following them. */
    def reordered(order: Seq[Int]): Either[WorkbookEditProblem, WorkbookElement] =
      checked(order.map(choice.options), multiple).flatMap(options => attempt(choice.copy(options = options,
        explanations = order.zipWithIndex.flatMap((old, now) => choice.explanations.get(old).map(now -> _)).toMap)))

    def withOptions(options: Seq[ChoiceOptionWorkbookContent]) =
      checked(options, multiple).flatMap(valid => attempt(choice.copy(options = valid)))

    val parts = choice.options.zipWithIndex.map { (option, index) =>
      val label = option.content match {
        case WorkbookContent.IdBasedContent(id) => Seq(Text("Option", id, Seq(TextKind.Plain, TextKind.Markdown)))
        case _ => Nil
      }
      // A single choice has one right option: marking one right marks the others wrong.
      label ++ option.gradingForChoice.map(_ => Flag("Correct", option.isCorrect, right => withOptions(choice.options.zipWithIndex.map {
        case (other, at) if at == index => other.copy(gradingForChoice = Some(GradingForChoice.whether(right)))
        case (other, _) if right && !multiple => other.copy(gradingForChoice = Some(GradingForChoice.whether(false)))
        case (other, _) => other
      })))
    }
    Seq(
      Text("Question", choice.config.instruction, Seq(TextKind.Plain, TextKind.Markdown)),
      Flag("Multiple", multiple, value => checked(choice.options, value).flatMap(_ =>
        attempt(choice.copy(config = choice.config.copy(allowMultipleSelected = Some(value)))))),
      Parts("Options", parts,
        add = draft => {
          val id = draft.newTextId(s"${choice.elementId.text}-option")
          val graded = choice.options.exists(_.gradingForChoice.isDefined)
          withOptions(choice.options :+ ChoiceOptionWorkbookContent(WorkbookContent(id), Option.when(graded)(GradingForChoice.whether(false))))
            .map(_ -> Placeholders.texts(id, draft.languages.availableHumanLanguages, Placeholders.answer(choice.options.size + 1)))
        },
        remove = index => reordered(choice.options.indices.filterNot(_ == index)),
        move = (index, steps) => {
          val to = (index + steps).max(0).min(choice.options.size - 1)
          val order = choice.options.indices.filterNot(_ == index)
          reordered(order.patch(to, Seq(index), 0))
        }))
  }
}
