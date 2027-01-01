package it.evadid.workbook.authoring

import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}
import it.evadid.workbook.elements.display.{LabeledWorkbookElement, ColumnPanel}
import it.evadid.workbook.interactions.predictRun.PredictRunInteraction
import it.evadid.workbook.elements.structure.{ExerciseContainer, ExerciseGroup, Workbook, WorkbookSection}

/** How the editor rebuilds a workbook's tree: the one place that knows which elements hold children and how to copy
  * them with other children. Elements are found by id, which is unique in a workbook (answers are stored by it).
  */
object WorkbookStructure {

  /** Whether elements can be added to `element`'s children, and of which kind: a section takes boxes, a box no boxes. */
  def holdsList(element: WorkbookElement): Boolean = element match {
    case _: WorkbookSection | _: ExerciseContainer | _: ExerciseGroup => true
    case _ => false
  }

  /** `element` with `children` in place of its own; `None` where its children cannot be replaced (most interactions', or a
    * panel's with another number of children).
    */
  def withChildren(element: WorkbookElement, children: Seq[WorkbookElement]): Option[WorkbookElement] = element match {
    case section: WorkbookSection => Some(section.copy(sectionContent = children))
    case container: ExerciseContainer => Some(container.copy(containerContent = children))
    case group: ExerciseGroup => Some(group.copy(elements = children))
    case panel: ColumnPanel => Option.when(children.size == panel.columns.size)(panel.copy(columns = children))
    case labeled: LabeledWorkbookElement[?] => children match {
      case Seq(base) => Some(LabeledWorkbookElement(labeled.elementId, base, labeled.label))
      case _ => None
    }
    case run: PredictRunInteraction => children match {
      case Seq(prediction) => PredictRunInteraction.asPrediction(prediction).map(asked => run.copy(prediction = asked))
      case _ => None
    }
    case other => Option.when(children == other.childrenOfThisElement)(other)
  }

  /** The element with `id` in `workbook`'s sections, with its parent's id (`None` for a section). */
  def find(workbook: Workbook, id: ElementId): Option[(WorkbookElement, Option[WorkbookElement])] = {
    def search(parent: WorkbookElement): Option[(WorkbookElement, Option[WorkbookElement])] =
      parent.childrenOfThisElement.collectFirst { case child if child.elementId == id => (child, Some(parent)) }
        .orElse(parent.childrenOfThisElement.iterator.flatMap(search).nextOption())

    workbook.sections.find(_.elementId == id).map(_ -> None).orElse(workbook.sections.iterator.flatMap(search).nextOption())
  }

  /** `workbook` with the element `id` replaced by `change` of it; `Left` names why it cannot be. */
  def replace(workbook: Workbook, id: ElementId)(change: WorkbookElement => WorkbookElement): Either[WorkbookEditProblem, Workbook] = {
    def inside(element: WorkbookElement): Either[WorkbookEditProblem, WorkbookElement] =
      if element.elementId == id then Right(change(element))
      else if !element.allChildrenFullSubtree.exists(_.elementId == id) then Right(element)
      else {
        val children = element.childrenOfThisElement.foldRight(Right(Nil): Either[WorkbookEditProblem, List[WorkbookElement]]) { (child, rest) =>
          rest.flatMap(done => inside(child).map(_ :: done))
        }
        children.flatMap(withChildren(element, _).toRight(WorkbookEditProblem.FixedChildren(element.elementId)))
      }

    if !workbook.sections.exists(section => section.elementId == id || section.allChildrenFullSubtree.exists(_.elementId == id))
    then Left(WorkbookEditProblem.NoElement(id))
    else workbook.sections.foldRight(Right(Nil): Either[WorkbookEditProblem, List[WorkbookSection]]) { (section, rest) =>
      rest.flatMap(done => inside(section).flatMap {
        case changed: WorkbookSection => Right(changed :: done)
        // Only the editor's own code could replace a section by another element: a technical failure, not a refusal.
        case other => Left(WorkbookEditProblem.Failed(s"${other.elementId} replaces a section by another element."))
      })
    }.map(sections => relinked(workbook.copy(sections = sections)))
  }

  /** `workbook` with every section's dependencies pointing at its current sections, by id; dependencies on sections it
    * no longer has are dropped. A section's metadata holds the sections themselves, so after any change of a section
    * the others would otherwise hold its old copy, and the saved workbook two elements with one id.
    */
  def relinked(workbook: Workbook): Workbook = {
    val byId = workbook.sections.map(section => section.elementId -> section).toMap

    def link(section: WorkbookSection, visiting: Set[ElementId]): WorkbookSection = {
      val current = byId.getOrElse(section.elementId, section)

      def linked(dependencies: Seq[WorkbookSection]) = dependencies.map(_.elementId).filter(id => byId.contains(id) && !visiting(id))
        .map(id => link(byId(id), visiting + section.elementId))

      current.copy(metadata = current.metadata.copy(
        sectionsRequiredBefore = linked(current.metadata.sectionsRequiredBefore),
        sectionsRecommendedBefore = linked(current.metadata.sectionsRecommendedBefore)))
    }

    workbook.copy(sections = workbook.sections.map(link(_, Set.empty)))
  }
}
