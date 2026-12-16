package it.evadid.workbook.content

import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.workbook.session.{AllWorkbookInfo, WorkbookConfig}
import it.evadid.workbook.abstractions.InteractionFormat.{LabeledCheckboxInteractionFormat, TextInteractionFormat}

import it.evadid.core.datastructures.language.*
import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.user.User
import it.evadid.workbook.abstractions.*
import it.evadid.core.datastructures.language.WorkbookContent
import it.evadid.workbook.elements.display.*
import it.evadid.workbook.elements.display.WorkbookImageElement.LanguageMapBasedWorkbookImageElement
import it.evadid.workbook.elements.display.LabeledWorkbookElement.{LabelType, WorkbookLabel}
import it.evadid.workbook.interactions.basic.*
import it.evadid.workbook.interactions.basic.LabeledNumberInteraction.NumberType
import it.evadid.workbook.interactions.codeTaskToggle.{AdvancedCodeRequirement, CodeTaskToggleInteraction, SketchDownloadInteraction}
import it.evadid.workbook.interactions.reorderExercise.ReorderInteraction
import it.evadid.workbook.interactions.sorting.sortingExercise.{SortingInteraction, SortingItem}
import it.evadid.workbook.interactions.sorting.sortingReasonExercise.{SortingReasonInteraction, SortingReasonItem}
import it.evadid.workbook.elements.structure.*
import it.evadid.workbook.elements.structure.Workbook.WorkbookMetadata
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.review.ReviewScheme

trait WorkbookFactory {

  def languages: LanguageConfig = LanguageConfig(List(German, English)) // todo remove default value

  def defaultSectionActiveNr: Int = 0

  def estimatedDurations: Map[String, Double] = Map() // todo remove default value

  def createEverything: AllWorkbookInfo = {
    val workbook = createWorkbook
    val section: Option[WorkbookSection] = workbook.sections.lift(defaultSectionActiveNr)
    //println("section active: " + section + "(" + workbook.sections.size + ")")
    val config = WorkbookConfig(section)
    AllWorkbookInfo(workbook, config, estimatedDurations)
  }

  private var id = 0

  /** A generated element ID, prefixed with [[workbookId]]: answers are stored by element ID, so two workbooks must never
    * generate the same ID for different exercises.
    */
  protected def nextId(prefix: String = "auto-id"): String = {
    require(workbookId != null, "workbookId must be initialized before elements are created")
    id = id + 1
    s"$workbookId-$prefix-$id"
  }

  def createWorkbook: Workbook

  def workbookId: String

  /** How submissions of this workbook are graded on the review page (the client's `SubmissionReviewPage`). */
  def reviewScheme: Option[ReviewScheme] = None

  /*
  Control
   */
  protected def createTextInput(id: String = nextId()): WorkbookInteractionElement[TextInteractionFormat.type] = {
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
        languages),
      sections)
  }

  protected def section(sectionId: String, langIdSectionTitle: String, sectionContent: Seq[WorkbookElement]): WorkbookSection = {
    WorkbookSection(sectionId, WorkbookSectionMetadata(LanguageMapContentId(langIdSectionTitle)), sectionContent)
  }

  protected def container(langIdContainerLabel: String, elements: Seq[WorkbookElement]): WorkbookStructureElement[WorkbookElement] = {
    //WorkbookElementGroup(List(containerTitle) ++ elements, Some(WorkbookGroupType.EXERCISE_CONTAINER))
    ExerciseContainer(nextId("container"), LanguageMapContentId(langIdContainerLabel), elements)
  }

  /** Text-choice authoring convenience; definitions and saved answers use WorkbookContent. Choices are graded when
   * the learner checks them, not on every selection; `explanations` (by option index) say why an option is right or
   * wrong. */
  protected def contentChoice(elementId: String, instruction: LanguageMapContentId, options: Seq[LanguageMapContentId],
      allowMultiple: Boolean = false, expected: Option[Seq[Int]] = None,
      explanations: Map[Int, LanguageMapContentId] = Map.empty): WorkbookContentChoiceInteraction = {
    import it.evadid.core.datastructures.language.WorkbookContent
    import it.evadid.workbook.interactions.choice.{ChoiceGrader, WorkbookContentChoiceInteraction}
    import WorkbookContentChoiceInteraction.*
    import it.evadid.workbook.abstractions.grading.*
    require(expected.forall(indices => indices.distinct == indices && indices.forall(options.indices.contains) && (allowMultiple || indices.size <= 1)),
      "Expected choices must belong to the exercise")
    WorkbookContentChoiceInteraction(elementId, ChoiceConfig(instruction, Some(allowMultiple), FeedbackRunningBehavior.RUN_ONLY_MANUALLY),
      options.zipWithIndex.map { (id, index) =>
        ChoiceOptionWorkbookContent(WorkbookContent(id), expected.map { indices =>
          val correct = indices.contains(index)
          GradingForChoice(if correct then GradingStatus.Correct else GradingStatus.Incorrect,
            if correct then LanguageMapContentId("digitalWorkbooks/correct") else ChoiceGrader.tryAgain)
        })
      }, explanations)
  }

  /*
  Basic Lines
   */

  /** Language-map text shown in the format its entries declare. */
  protected def contentDisplay(langIdContent: String): WorkbookElement = ContentDisplay(nextId(), WorkbookContent(LanguageMapContentId(langIdContent)))

  def imageResources(idWithImageLocation: LanguageMapContentId): WorkbookImageElement = {
    LanguageMapBasedWorkbookImageElement(nextId("img"), idWithImageLocation, ResourceLocation.WorkbookResources)
  }

  protected def labeledInstruction(titleMapId: String, bodyMapId: String, labelType: LabelType): LabeledWorkbookElement[WorkbookElement] = {
    val instruction: WorkbookElement = contentDisplay(bodyMapId)
    LabeledWorkbookElement(nextId(), instruction, WorkbookLabel(LanguageMapContentId(titleMapId), labelType))
  }

  protected def instructionLabeledPair(titleMapId: String, bodyMapId: String, labelType: LabelType): LabeledWorkbookElement[WorkbookElement] =
    labeledInstruction(titleMapId, bodyMapId, labelType)

  protected def instructionCollapsibleHint(titleMapId: String, bodyMapId: String, initiallyCollapsed: Boolean = true): CollapsibleInstructionElement =
    CollapsibleInstructionElement(nextId(), LanguageMapContentId(titleMapId), LanguageMapContentId(bodyMapId), initiallyCollapsed)


  protected def checklist(langIdCheckboxLabel: String, elementId: String = nextId()): WorkbookInteractionElement[LabeledCheckboxInteractionFormat.type] = {
    LabeledCheckboxInteraction(elementId, LanguageMapContentId(langIdCheckboxLabel))
  }

  protected def numberInput(
                             langIdNumberLabel: String,
                             numberType: NumberType,
                             defaultValue: String = "0",
                             diff: BigDecimal = BigDecimal(1),
                             elementId: String = nextId()
                           ): WorkbookInteractionElement[TextInteractionFormat.type] = {
    LabeledNumberInteraction(elementId, LanguageMapContentId(langIdNumberLabel), numberType, defaultValue, diff)
  }

  /*
  Common Interactions
   */

  protected def codeReorder(
                             baseId: String,
                             snippets: Seq[String],
                             programmingLanguage: ProgrammingLanguage,
                             hints: Seq[LanguageMapContentId] = List.empty,
                             orderConstraints: Seq[(Int, Int)] = Nil
                           ): ReorderInteraction.ReorderCodeInteraction = {
    ReorderInteraction.ReorderCodeInteraction(baseId, snippets, programmingLanguage, hints = hints, orderConstraints = orderConstraints)
  }

  protected def codeTaskToggle(
                                reorderId: String,
                                snippets: Seq[String],
                                codeEditorTitle: String,
                                advancedCodeTemplate: String,
                                hints: Seq[LanguageMapContentId] = List.empty,
                                orderConstraints: Seq[(Int, Int)] = Nil,
                                advancedRequirements: Seq[AdvancedCodeRequirement] = Nil,
                                advancedSuccessMessage: String = InteractionEditorLabel.CodeTaskToggle("AdvancedFeedbackSuccess").fullId
                              ): CodeTaskToggleInteraction = {
    CodeTaskToggleInteraction(
      nextId(reorderId + "-toggle"),
      codeReorder(reorderId, snippets, AppLanguage.C, hints, orderConstraints),
      LanguageMapContentId(codeEditorTitle),
      advancedCodeTemplate,
      advancedRequirements,
      LanguageMapContentId(advancedSuccessMessage)
    )
  }

  protected def sketchDownload(
                                buttonLabelKey: String,
                                sketchContent: String,
                                filename: String,
                                id: String,
                                unlockWhenReorderCorrect: String
                              ): SketchDownloadInteraction = {
    SketchDownloadInteraction(
      nextId(id),
      LanguageMapContentId(buttonLabelKey),
      filename,
      sketchContent,
      unlockWhenReorderCorrect
    )
  }

  protected def sortingExercise(
                                 id: String,
                                 fieldKeys: Seq[String],
                                 items: Seq[(String, Int, String)]
                               ): SortingInteraction = {
    SortingInteraction(
      elementId = id,
      fields = fieldKeys.map(key => WorkbookContent(LanguageMapContentId(key))),
      items = items.map { case (labelKey, correctFieldIndex, errorKey) =>
        SortingItem(WorkbookContent(LanguageMapContentId(labelKey)), correctFieldIndex, LanguageMapContentId(errorKey))
      }
    )
  }

  protected def sortingReasonExercise(
                                       id: String,
                                       fieldKeys: Seq[String],
                                       items: Seq[(String, Int, String, String)]
                                     ): SortingReasonInteraction = {
    SortingReasonInteraction(
      elementId = id,
      fields = fieldKeys.map(key => WorkbookContent(LanguageMapContentId(key))),
      items = items.map { case (labelKey, correctFieldIndex, errorKey, reasonPromptKey) =>
        SortingReasonItem(
          WorkbookContent(LanguageMapContentId(labelKey)),
          correctFieldIndex,
          LanguageMapContentId(errorKey),
          LanguageMapContentId(reasonPromptKey)
        )
      }
    )
  }


}
