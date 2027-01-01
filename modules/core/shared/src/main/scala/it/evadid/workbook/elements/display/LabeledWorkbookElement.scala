package it.evadid.workbook.elements.display

import it.evadid.core.util.error.SerializedException

import it.evadid.workbook.serialization.WorkbookElementFactory.constructorLayout

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.{ElementId, WorkbookDisplayElement, WorkbookElement}
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.elements.display.LabeledWorkbookElement.WorkbookLabel
import it.evadid.workbook.elements.structure.ExerciseGroup
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementReference, WorkbookElementSerializable}
import upickle.default.*
import upickle.implicits.key

case class LabeledWorkbookElement[T <: WorkbookElement](override val elementId: ElementId, baseElement: T, label: WorkbookLabel) extends WorkbookDisplayElement {
  override lazy val childrenOfThisElement: Seq[WorkbookElement] = List(baseElement)

  override def shownContents: Seq[WorkbookContent] = Seq(WorkbookContent(label.contentId))

  override val associatedFactory: WorkbookElementFactory[? <: WorkbookElement] = LabeledWorkbookElement.factory
}

object LabeledWorkbookElement {

  /** A labelled text: `body` under the heading `title`, coloured by `labelType`; the text itself is `<id>-body`. */
  def text(elementId: ElementId, title: LanguageMapContentId, body: LanguageMapContentId, labelType: LabelType): LabeledWorkbookElement[WorkbookElement] =
    LabeledWorkbookElement(elementId, ContentDisplay.text(ElementId(s"${elementId.text}-body"), body), WorkbookLabel(title, labelType))

  /** A term box (a term, concept or example): its title `<term>Title` above the text `term`. */
  def term(elementId: ElementId, term: LanguageMapContentId): LabeledWorkbookElement[WorkbookElement] =
    text(elementId, LanguageMapContentId(term.languageMapId, s"${term.entryKey}title"), term, TermLabel)

  /** A labelled box of several parts, e.g. a text with a picture or table between its paragraphs; the parts are the
    * group `<id>-body`.
    */
  def group(elementId: ElementId, title: LanguageMapContentId, labelType: LabelType, parts: Seq[WorkbookElement]): LabeledWorkbookElement[WorkbookElement] =
    LabeledWorkbookElement(elementId, ExerciseGroup(ElementId(s"${elementId.text}-body"), parts), WorkbookLabel(title, labelType))

  lazy val factory: WorkbookElementFactory[LabeledWorkbookElement[WorkbookElement]] = new WorkbookElementFactory[LabeledWorkbookElement[WorkbookElement]]() {
    override lazy val elementMapAndOrderForConstructorLike = constructorLayout("elementId", "baseElement", "label")

    override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Either[SerializedException, Set[ElementId]] =
      element.getElementAs[WorkbookElementReference]("baseElement").map(ref => Set(ref.referencedId))

    override def toSerializableElement(element: LabeledWorkbookElement[WorkbookElement]): WorkbookElementSerializable = {
      toFactoryBase(element)
        .withElementAddedAs[WorkbookElementReference]("baseElement", element.baseElement.asRef)
        .withElementAddedAs[WorkbookLabel]("label", element.label)
    }

    override def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): Either[SerializedException, LabeledWorkbookElement[WorkbookElement]] =
      for {
        base <- element.getAndResolveWorkbookElement[WorkbookElement]("baseElement", parsedElements)
        label <- element.getElementAs[WorkbookLabel]("label")
      } yield LabeledWorkbookElement(element.elementId, base, label)
  }

  @key("WorkbookLabel")
  case class WorkbookLabel(contentId: LanguageMapContentId, labelType: LabelType) derives ReadWriter

  /** `teachersOnly`: the box is shown only in the teacher mode ([[it.evadid.workbook.session.user.AccountStatus.usesTeacherMode]]). */
  sealed trait LabelType(val associatedCssString: String, val teachersOnly: Boolean = false) derives ReadWriter

  @key("SafetyLabel")
  case object SafetyLabel extends LabelType("instruction-safety");

  @key("GoalLabel")
  case object GoalLabel extends LabelType("instruction-goal");

  @key("TaskLabel")
  case object TaskLabel extends LabelType("instruction-task");

  @key("HintLabel")
  case object HintLabel extends LabelType("instruction-hint")

  /** A term, concept or worked example the learner should keep, as in a glossary box of a source workbook. */
  @key("TermLabel")
  case object TermLabel extends LabelType("instruction-term")

  /** A passage of a workbook's running story, as in a story box of the source. */
  @key("StoryLabel")
  case object StoryLabel extends LabelType("instruction-story")

  /** Marks what a migrated workbook does not offer yet, so that it stays visible until it is done. */
  @key("TodoLabel")
  case object TodoLabel extends LabelType("instruction-todo")

  /** Material for teachers, such as a suggested solution: shown only in the teacher mode, but the workbook reaches
    * every browser, so it is a convenience and no protection. */
  @key("TeacherLabel")
  case object TeacherLabel extends LabelType("instruction-teacher", teachersOnly = true)

}
