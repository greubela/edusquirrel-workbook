package it.evadid.workbook.content

import it.evadid.workbook.elements.structure.LevelConfig
import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.workbook.session.{AllWorkbookInfo, WorkbookConfig}
import it.evadid.workbook.abstractions.InteractionFormat.{LabeledCheckboxInteractionFormat, TextInteractionFormat}

import it.evadid.core.datastructures.language.*
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.workbook.session.user.User
import it.evadid.workbook.abstractions.*
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.elements.display.*
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{LabelType, WorkbookLabel}
import it.evadid.workbook.interactions.basic.*
import it.evadid.workbook.interactions.basic.LabeledNumberInteraction.NumberType
import it.evadid.workbook.interactions.reorderExercise.ReorderInteraction
import it.evadid.workbook.interactions.assignment.{AssignmentInteraction, AssignmentItem}
import it.evadid.workbook.elements.structure.*
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.review.ReviewScheme
import it.evadid.vm.naming.NamingStyle

trait WorkbookFactory {

  def languages: LanguageConfig = LanguageConfig(List(German, English)) // todo remove default value

  def defaultSectionActiveNr: Int = 0

  def estimatedDurations: Map[String, Double] = Map() // todo remove default value

  def createEverything: AllWorkbookInfo = {
    val workbook = createWorkbook
    val section: Option[WorkbookSection] = workbook.sections.lift(defaultSectionActiveNr)
    val config = WorkbookConfig(section)
    AllWorkbookInfo(workbook, config, estimatedDurations)
  }

  def createWorkbook: Workbook

  def workbookId: WorkbookId

  /** The levels the workbook offers; none by default. */
  def levels: LevelConfig = LevelConfig.none

  /** How submissions of this workbook are graded on the review page (the client's `SubmissionReviewPage`). */
  def reviewScheme: Option[ReviewScheme] = None

  /*
  Element IDs: every element is named by hand after what it shows or asks, never after its position, so inserting an
  element leaves the others' stored answers in place. Interaction IDs start with their type (`text-`, `check-`,
  `number-`, `program-`, `choice-`, ...), so a changed type gets a fresh key instead of an unreadable history. The same
  exercise may keep its ID in several workbooks: answers are stored per workbook. IDs are kebab-case; one derived from a
  language-map key goes through [[nameFromKey]].
   */

  /** `key` (camelCase, dotted or both, such as `componentArduino` or `lossless.task1.title`) in kebab-case. */
  protected def nameFromKey(key: String): String =
    key.split('.').toList.flatMap(NamingStyle.fromAnyNotationToParts).mkString("-")

  /*
  Control
   */
  protected def createTextInput(id: ElementId): WorkbookInteractionElement[TextInteractionFormat.type] = {
    TextInteraction(id)
  }

  /*
  Structure
   */
  protected def workbook(langIdWorkbookTitle: String, sections: Seq[WorkbookSection], user: User): Workbook = {
    Workbook(
      workbookId,
      WorkbookMetadata(
        Set(user),
        Set(),
        LanguageMapContentId(langIdWorkbookTitle),
        languages,
        levels),
      sections)
  }

  protected def section(sectionId: ElementId, langIdSectionTitle: String, sectionContent: Seq[WorkbookElement]): WorkbookSection = {
    WorkbookSection(sectionId, WorkbookSectionMetadata(LanguageMapContentId(langIdSectionTitle)), sectionContent)
  }

  protected def container(id: ElementId, langIdContainerLabel: String, elements: Seq[WorkbookElement]): WorkbookStructureElement[WorkbookElement] = {
    ExerciseContainer(id, LanguageMapContentId(langIdContainerLabel), elements)
  }

  /** Text-choice authoring convenience; definitions and saved answers use WorkbookContent. Choices are graded when
    * the learner checks them, not on every selection; `explanations` (by option index) say why an option is right or
    * wrong. */
  protected def contentChoice(elementId: ElementId, instruction: LanguageMapContentId, options: Seq[LanguageMapContentId],
      allowMultiple: Boolean = false, expected: Option[Seq[Int]] = None,
      explanations: Map[Int, LanguageMapContentId] = Map.empty, hintCards: Seq[LanguageMapContentId] = Nil): WorkbookContentChoiceInteraction = {
    import it.evadid.workbook.elements.WorkbookContent
    import it.evadid.workbook.interactions.choice.{ChoiceGrader, WorkbookContentChoiceInteraction}
    import WorkbookContentChoiceInteraction.*
    import it.evadid.workbook.abstractions.grading.*
    require(expected.forall(indices => indices.distinct == indices && indices.forall(options.indices.contains) && (allowMultiple || indices.size <= 1)),
      "Expected choices must belong to the exercise")
    WorkbookContentChoiceInteraction(elementId, ChoiceConfig(instruction, Some(allowMultiple), FeedbackRunningBehavior.RUN_ONLY_MANUALLY),
      options.zipWithIndex.map { (id, index) =>
        ChoiceOptionWorkbookContent(WorkbookContent(id), expected.map { indices =>
          val correct = indices.contains(index)
          GradingForChoice(if correct then Verdict.Correct else Verdict.Incorrect,
            if correct then LanguageMapContentId("digitalWorkbooks/correct") else ChoiceGrader.tryAgain)
        })
      }, explanations, hintCards)
  }

  /*
  Basic Lines
   */

  /** Language-map text shown in the format its entries declare. */
  protected def contentDisplay(id: ElementId, langIdContent: String): ContentDisplay = ContentDisplay(id, WorkbookContent(LanguageMapContentId(langIdContent)))

  /** For each key, the language-map text `<languageMapId>/<key>` (ID `<idPrefix>-<key>-prompt`) followed by a text
    * input `<idPrefix>-<key>` for the learner's answer.
    */
  protected def reflectionPrompts(languageMapId: String, idPrefix: String, keys: Seq[String]): List[WorkbookElement] =
    keys.toList.flatMap(key => List(contentDisplay(ElementId(s"$idPrefix-$key-prompt"), s"$languageMapId/$key"),
      createTextInput(ElementId(s"$idPrefix-$key"))))

  /** A labelled box of several parts, e.g. a text with a picture or table between its paragraphs; the parts are the
    * group `<id>-body`.
    */
  protected def labeledGroup(id: ElementId, titleMapId: String, parts: Seq[WorkbookElement], labelType: LabelType): LabeledWorkbookElement[WorkbookElement] =
    LabeledWorkbookElement(id, ExerciseGroup(ElementId(s"${id.text}-body"), parts), WorkbookLabel(LanguageMapContentId(titleMapId), labelType))

  /** A labelled text; the text itself is `<id>-body`. */
  protected def labeledInstruction(id: ElementId, titleMapId: String, bodyMapId: String, labelType: LabelType): LabeledWorkbookElement[WorkbookElement] = {
    val instruction: WorkbookElement = contentDisplay(ElementId(s"${id.text}-body"), bodyMapId)
    LabeledWorkbookElement(id, instruction, WorkbookLabel(LanguageMapContentId(titleMapId), labelType))
  }

  protected def instructionCollapsibleHint(id: ElementId, titleMapId: String, bodyMapId: String, initiallyCollapsed: Boolean = true): CollapsibleInstructionElement =
    CollapsibleInstructionElement(id, LanguageMapContentId(titleMapId), LanguageMapContentId(bodyMapId), initiallyCollapsed)


  protected def checklist(elementId: ElementId, langIdCheckboxLabel: String): WorkbookInteractionElement[LabeledCheckboxInteractionFormat.type] = {
    LabeledCheckboxInteraction(elementId, LanguageMapContentId(langIdCheckboxLabel))
  }

  protected def numberInput(
      elementId: ElementId,
      langIdNumberLabel: String,
      numberType: NumberType,
      defaultValue: String = "0",
      diff: BigDecimal = BigDecimal(1)
  ): WorkbookInteractionElement[TextInteractionFormat.type] = {
    LabeledNumberInteraction(elementId, LanguageMapContentId(langIdNumberLabel), numberType, defaultValue, diff)
  }

  /*
  Common Interactions
   */

  protected def codeReorder(
      baseId: ElementId,
      snippets: Seq[String],
      programmingLanguage: ProgrammingLanguage,
      hints: Seq[LanguageMapContentId] = List.empty,
      orderConstraints: Seq[(Int, Int)] = Nil
  ): ReorderInteraction = {
    ReorderInteraction.codeLines(baseId, snippets, programmingLanguage, hints = hints, orderConstraints = orderConstraints)
  }

  protected def sortingExercise(
      id: ElementId,
      fieldKeys: Seq[String],
      items: Seq[(String, Int, String)]
  ): AssignmentInteraction =
    AssignmentInteraction.sortingImmediateFeedback(id, fieldKeys.map(key => WorkbookContent(LanguageMapContentId(key))),
      items.map((labelKey, correctFieldIndex, errorKey) =>
        (WorkbookContent(LanguageMapContentId(labelKey)), correctFieldIndex, LanguageMapContentId(errorKey))))

  /** Items by their label, expected field, wrong feedback, reason prompt and optional explanation keys. */
  protected def sortingReasonExercise(
      id: ElementId,
      fieldKeys: Seq[String],
      items: Seq[(String, Int, String, String, Option[String])],
      immediateFeedback: Boolean = true
  ): AssignmentInteraction =
    AssignmentInteraction.sortingWithReason(id, fieldKeys.map(key => WorkbookContent(LanguageMapContentId(key))),
      items.map((labelKey, correctFieldIndex, errorKey, reasonPromptKey, explanationKey) => (AssignmentItem(WorkbookContent(LanguageMapContentId(labelKey)),
        Some(LanguageMapContentId(errorKey)), Some(LanguageMapContentId(reasonPromptKey)), explanationKey.map(LanguageMapContentId(_))),
        correctFieldIndex)), immediateFeedback)


}
