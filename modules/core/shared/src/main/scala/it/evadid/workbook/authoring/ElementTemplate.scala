package it.evadid.workbook.authoring

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.core.datastructures.language.serialization.abstractions.LanguageMapEntry
import it.evadid.core.datastructures.language.{LanguageMapContent, LanguageMapContentId, LanguageScope}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.vm.state.{ProgrammingState, ProgrammingStateTextBased}
import it.evadid.workbook.abstractions.WorkbookElement
import it.evadid.workbook.elements.display.{CollapsibleInstructionElement, ContentDisplay}
import it.evadid.workbook.elements.structure.{ExerciseContainer, WorkbookSection}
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
    case _ => Nil
  }
}
