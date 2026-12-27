package it.evadid.workbook.interactions.codeTaskToggle

import it.evadid.workbook.serialization.WorkbookElementFactory.constructorLayout

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.interactions.reorderExercise.ReorderInteraction
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementReference, WorkbookElementSerializable}

import it.evadid.workbook.abstractions.*
import it.evadid.workbook.abstractions.InteractionFormat.*

/** A reorder task for beginners that learners can switch to writing the code themselves (Arduino C in the plant workbook).
  * To do (docs/project/interaction-consolidation.md): stays as it is until Arduino C is planned as a language of
  * `ProgrammingExercise`; its code check runs in the editor (`AdvancedCodeCheckResult`) instead of a grader.
  */
case class CodeTaskToggleInteraction(
    override val elementId: ElementId,
    reorder: ReorderInteraction.ReorderCodeInteraction,
    codeEditorTitle: LanguageMapContentId,
    advancedCodeTemplate: String,
    advancedRequirements: Seq[AdvancedCodeRequirement] = Nil,
    advancedSuccessMessage: LanguageMapContentId = InteractionEditorLabel.CodeTaskToggle("AdvancedFeedbackSuccess")
) extends WorkbookInteractionElement[CodeTaskToggleInteractionFormat.type] {

  override val associatedFactory = CodeTaskToggleInteraction.factory

  override val defaultValue: CodeTaskToggleState = CodeTaskToggleState(
    isBeginnerMode = true,
    advancedCode = advancedCodeTemplate
  )

  override lazy val childrenOfThisElement: Seq[WorkbookElement] = List(reorder)

  override lazy val allInteractionsInThisInstance: Seq[WorkbookInteractionElement[? <: InteractionFormat]] = List(this.asInstanceOf[WorkbookInteractionElement[? <: InteractionFormat]], reorder.asInstanceOf[WorkbookInteractionElement[? <: InteractionFormat]])
}

object CodeTaskToggleInteraction {
  val factory: WorkbookElementFactory[CodeTaskToggleInteraction] = new WorkbookElementFactory[CodeTaskToggleInteraction] {
    override lazy val elementMapAndOrderForConstructorLike = constructorLayout("elementId", "reorder", "codeEditorTitle", "advancedCodeTemplate", "advancedRequirements", "advancedSuccessMessage")

    override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Set[ElementId] = Set(element.getElementAs[WorkbookElementReference]("reorder").referencedId)

    override def toSerializableElement(e: CodeTaskToggleInteraction) = {
      toFactoryBase(e)
        .withElementAddedAs("reorder", e.reorder.asRef)
        .withElementAddedAs[LanguageMapContentId]("codeEditorTitle", e.codeEditorTitle)
        .withElementAdded("advancedCodeTemplate", e.advancedCodeTemplate)
        .withElementsAddedAs("advancedRequirements", e.advancedRequirements)
        .withElementAddedAs("advancedSuccessMessage", e.advancedSuccessMessage)
    }

    override def fromSerializedElement(f: WorkbookElementSerializable, parsed: Map[ElementId, WorkbookElement]) = {
      CodeTaskToggleInteraction(
        f.elementId,
        f.getAndResolveWorkbookElement[ReorderInteraction.ReorderCodeInteraction]("reorder", parsed),
        f.getElementAs[LanguageMapContentId]("codeEditorTitle"), f.getElementAs("advancedCodeTemplate"),
        f.getElementsAs[AdvancedCodeRequirement]("advancedRequirements"),
        f.getElementAs[LanguageMapContentId]("advancedSuccessMessage"))
    }
  }
}
