package it.evadid.workbook.serialization

import it.evadid.core.util.io.JsonText
import it.evadid.workbook.interactions.programming.{ProgrammingExercise, ProgrammingExerciseStage}

import it.evadid.workbook.interactions.compression.CompressionExperimentInteraction
import it.evadid.workbook.interactions.evacuation.EvacuationSimulationInteraction
import it.evadid.workbook.interactions.evacuation.EvacuationConstructFloorInteraction
import it.evadid.workbook.interactions.evacuation.EvacuationFlowInteraction
import it.evadid.core.util.io.Serializer
import it.evadid.core.util.io.serializer.{ConstructorLikeSerializer, Persisted, PersistedNames}
import it.evadid.core.util.io.serializer.ConstructorLikeSerializer.VariableDisplayConfig
import it.evadid.core.util.error.SerializedException
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}
import it.evadid.workbook.elements.display.WorkbookImageElement.LanguageMapBasedWorkbookImageElement
import it.evadid.workbook.elements.display.{ContentDisplay, CollapsibleInstructionElement, LabeledWorkbookElement, TwoColumnPanel, WorkbookSubmissionElement}
import it.evadid.workbook.interactions.qr.CreateQrCodeInteraction
import it.evadid.workbook.interactions.basic.{LabeledCheckboxInteraction, LabeledNumberInteraction, MessagingInteraction, TextInteraction}
import it.evadid.workbook.interactions.codeTaskToggle.{CodeTaskToggleInteraction, SketchDownloadInteraction}
import it.evadid.workbook.interactions.gpt.GptInteractionElement
import it.evadid.workbook.interactions.gpt.TextInputWithScaffoldingAndGrading
import it.evadid.workbook.interactions.sql.SqlCommandExercise
import it.evadid.workbook.interactions.reorderExercise.ReorderInteraction
import it.evadid.workbook.interactions.matching.{LikertScaleInteraction, MatchingInteraction}
import it.evadid.workbook.interactions.programming.findLine.FindLineProgrammingExercise
import it.evadid.workbook.interactions.slideshow.*
import it.evadid.workbook.elements.structure.{ExerciseContainer, ExerciseGroup, ExerciseSelection, Workbook, WorkbookSection}
import it.evadid.workbook.interactions.mailbox.MailboxInteraction
import upickle.default
import upickle.default.*

import scala.annotation.tailrec
import it.evadid.workbook.interactions.choice.*
import it.evadid.workbook.interactions.neuron.ThresholdNeuronInteraction
import it.evadid.workbook.interactions.table.AnswerTableInteraction
import it.evadid.workbook.interactions.plot.CoordinatePlotInteraction
import it.evadid.workbook.interactions.pixel.BinaryPixelInteraction
import it.evadid.workbook.interactions.blockchain.SquareMiddleHashInteraction
import it.evadid.workbook.interactions.blockchain.Sha256Interaction
import it.evadid.workbook.interactions.blockchain.BlockchainInteraction
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.*
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleStitchRecreateShapeInteractionLegacy
import it.evadid.workbook.interactions.sorting.sortingExercise.SortingInteraction
import it.evadid.workbook.interactions.sorting.sortingReasonExercise.SortingReasonInteraction
import it.evadid.workbook.interactions.text.UnicodeComparisonInteraction
import it.evadid.core.datastructures.language.LanguageMapContentId

object WorkbookElementFactory {

  /** The constructor-like layout naming the element ID first, then one field per position. */
  def constructorLayout(fields: String*): Map[Int, Seq[VariableDisplayConfig]] =
    fields.zipWithIndex.map((field, index) => index -> List(VariableDisplayConfig(field, index == 0))).toMap

  /** A leaf element whose fields are written and read in `constructorFieldOrder`. */
  trait SimpleWorkbookElementFactory[T <: WorkbookElement] extends NoRefsElementFactory[T] {
    protected def constructorFieldOrder: Seq[String]

    override lazy val elementMapAndOrderForConstructorLike: Map[Int, Seq[VariableDisplayConfig]] = constructorLayout(constructorFieldOrder *)

    override def toSerializableElement(element: T): WorkbookElementSerializable = finishSerialization(toFactoryBase(element), element)

    override def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): T =
      finishDeserialization(element)

    def finishSerialization(baseElement: WorkbookElementSerializable, infoElement: T): WorkbookElementSerializable

    def finishDeserialization(element: WorkbookElementSerializable): T
  }

  trait NoContentElementFactory[T <: WorkbookElement] extends SimpleWorkbookElementFactory[T] {
    override protected val constructorFieldOrder: Seq[String] = List("elementId")

    override def finishSerialization(baseElement: WorkbookElementSerializable, infoElement: T): WorkbookElementSerializable = baseElement

    override def finishDeserialization(element: WorkbookElementSerializable): T = callConstructor(element.elementId)

    def callConstructor(elementId: ElementId): T
  }

  trait SingleContentElementFactory[T <: WorkbookElement] extends SimpleWorkbookElementFactory[T] {
    override protected val constructorFieldOrder: Seq[String] = List("elementId", "content")

    def readContent(infoElement: T): LanguageMapContentId

    override def finishSerialization(baseElement: WorkbookElementSerializable, infoElement: T): WorkbookElementSerializable =
      baseElement.withElementAddedAs("content", readContent(infoElement))

    override def finishDeserialization(element: WorkbookElementSerializable): T =
      finishDeserialization(element.elementId, element.getElementAs("content"))

    def finishDeserialization(elementId: ElementId, content: LanguageMapContentId): T
  }

  val serializerRefBasedJson: Serializer[WorkbookElement] = new Serializer[WorkbookElement]() {
    override def serialize(obj: WorkbookElement): String = {
      val ser = obj.associatedFactory.toSelfContainedElementUnsafe(obj)
      JsonText.write(ser)
    }

    override def deserialize(str: String): WorkbookElement = {
      val ser = JsonText.read[WorkbookElementSerializable](str)
      parse(ser, Map())
    }
  }

  val serializerRegularJsonWorkbook: Serializer[Workbook] = serializerRefBasedJson.map(_.asInstanceOf[Workbook], _.asInstanceOf[WorkbookElement])

  val serializerConstructorLike: Serializer[WorkbookElement] = new Serializer[WorkbookElement]() {
    override def serialize(obj: WorkbookElement): String = {
      obj.associatedFactory.toStringConstructorLikeUnsafe(obj)
    }

    override def deserialize(str: String): WorkbookElement = {
      val ser = WorkbookElementSerializable.fromStringConstructorLike(str)
      parse(ser, Map())
    }
  }

  trait NoRefsElementFactory[T <: WorkbookElement] extends WorkbookElementFactory[T] {
    override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Set[ElementId] = Set()

    override def serializedElementKeysThatContainOtherSerializations(element: WorkbookElementSerializable): Set[String] = Set()

    override def addElementsToSerialization(element: T): Map[String, ujson.Value] = Map()
  }

  /** A persisted element type: saved elements name their factory by `persistedName` in `elementType`. */
  final case class ElementType(persistedName: String, factory: WorkbookElementFactory[? <: WorkbookElement]) extends Persisted

  /** Every element type; element classes are not sealed, so the list is kept here. */
  lazy val registry: PersistedNames[ElementType] = PersistedNames(List(
    ElementType("TwoColumnPanel", TwoColumnPanel.factory),
    ElementType("ExerciseGroup", ExerciseGroup.factory),
    ElementType("CompressionExperimentInteraction", CompressionExperimentInteraction.factory),
    ElementType("CreateQrCodeInteraction", CreateQrCodeInteraction.factory),
    ElementType("MailboxInteraction", MailboxInteraction.factory),
    ElementType("WorkbookContentChoiceInteraction", WorkbookContentChoiceInteraction.factory),
    ElementType("AnswerTableInteraction", AnswerTableInteraction.factory),
    ElementType("CoordinatePlotInteraction", CoordinatePlotInteraction.factory),
    ElementType("BinaryPixelInteraction", BinaryPixelInteraction.factory),
    ElementType("SquareMiddleHashInteraction", SquareMiddleHashInteraction.factory),
    ElementType("Sha256Interaction", Sha256Interaction.factory),
    ElementType("BlockchainInteraction", BlockchainInteraction.factory),
    ElementType("EvacuationSimulationInteraction", EvacuationSimulationInteraction.factory),
    ElementType("EvacuationConstructFloorInteraction", EvacuationConstructFloorInteraction.factory),
    ElementType("EvacuationFlowInteraction", EvacuationFlowInteraction.factory),
    ElementType("UnicodeComparisonInteraction", UnicodeComparisonInteraction.factory),
    ElementType("ThresholdNeuronInteraction", ThresholdNeuronInteraction.factory),
    ElementType("Workbook", Workbook.factory),
    ElementType("LabeledWorkbookElement", LabeledWorkbookElement.factory),
    ElementType("CollapsibleInstructionElement", CollapsibleInstructionElement.factory),
    ElementType("ContentDisplay", ContentDisplay.factory),
    ElementType("WorkbookSubmissionElement", WorkbookSubmissionElement.factory),
    ElementType("TextInteraction", TextInteraction.factory),
    ElementType("MessagingInteraction", MessagingInteraction.factory),
    ElementType("LabeledCheckboxInteraction", LabeledCheckboxInteraction.factory),
    ElementType("LabeledNumberInteraction", LabeledNumberInteraction.factory),
    ElementType("SketchDownloadInteraction", SketchDownloadInteraction.factory),
    ElementType("CodeTaskToggleInteraction", CodeTaskToggleInteraction.factory),
    ElementType("ReorderCodeInteraction", ReorderInteraction.ReorderCodeInteraction.factory),
    ElementType("ReorderMapIdInteraction", ReorderInteraction.ReorderMapIdInteraction.factory),
    ElementType("MatchingInteraction", MatchingInteraction.factory),
    ElementType("LikertScaleInteraction", LikertScaleInteraction.factory),
    ElementType("SortingInteraction", SortingInteraction.factory),
    ElementType("SortingReasonInteraction", SortingReasonInteraction.factory),
    ElementType("GptInteractionElement", GptInteractionElement.factory),
    ElementType("TextInputWithScaffoldingAndGrading", TextInputWithScaffoldingAndGrading.factory),
    ElementType("WorkbookSection", WorkbookSection.factory),
    ElementType("ExerciseContainer", ExerciseContainer.factory),
    ElementType("ExerciseSelection", ExerciseSelection.factory),
    ElementType("Slideshow", Slideshow.factory),
    ElementType("TurtleStitchRecreateShapeInteractionLegacy", TurtleStitchRecreateShapeInteractionLegacy.factory),
    ElementType("SqlCommandExercise", SqlCommandExercise.factory),
    ElementType("ProgrammingExercise", ProgrammingExercise.factory),
    ElementType("ProgrammingExerciseStage", ProgrammingExerciseStage.factory),
    ElementType("SortListExercise", SortListExercise.factory),
    ElementType("FindLineProgrammingExercise", FindLineProgrammingExercise.factory),
    ElementType("LanguageMapBasedWorkbookImageElement", LanguageMapBasedWorkbookImageElement.factory)
  ))

  private lazy val byFactory: Map[WorkbookElementFactory[? <: WorkbookElement], ElementType] = registry.all.map(entry => entry.factory -> entry).toMap

  /** The persisted type name of `element`, taken from the registry. */
  def persistedNameOf(element: WorkbookElement): String =
    byFactory.get(element.associatedFactory).map(_.persistedName)
      .getOrElse(throw SerializedException(s"No persisted type registered for WorkbookElement ${element.elementId}"))

  private[workbook] def factoryFor(elementType: String): WorkbookElementFactory[? <: WorkbookElement] = registry.read(elementType).factory

  def parse(element: WorkbookElementSerializable, knownElements: Map[ElementId, WorkbookElement] = Map()): WorkbookElement = {
    parseAll(List(element), knownElements).head
  }

  def parseAll(elementsInOrder: Seq[WorkbookElementSerializable], knownElements: Map[ElementId, WorkbookElement] = Map()): Seq[WorkbookElement] = {
    parseAll(elementsInOrder, elementsInOrder, knownElements, Set.empty[ElementId])._1
  }

  def parseAllAsMap(elementsInOrder: Seq[WorkbookElementSerializable], knownElements: Map[ElementId, WorkbookElement] = Map()): Map[ElementId, WorkbookElement] = {
    parseAll(elementsInOrder, elementsInOrder, knownElements, Set.empty[ElementId])._2
  }

  /** The outcome of one pass over the open elements. */
  private final case class ParsePass(
      finished: Map[ElementId, WorkbookElement] = Map.empty,
      stillOpen: Vector[WorkbookElementSerializable] = Vector.empty,
      provided: Vector[WorkbookElementSerializable] = Vector.empty,
      expandedIds: Set[ElementId]
  )

  @tailrec
  private def parseAll(
      elementsInOrder: Seq[WorkbookElementSerializable],
      open: Seq[WorkbookElementSerializable],
      alreadyParsed: Map[ElementId, WorkbookElement],
      expandedRegistryIds: Set[ElementId]
  ): (Seq[WorkbookElement], Map[ElementId, WorkbookElement]) = {
    if (open.isEmpty) {
      val notYetParsed = elementsInOrder.filter(el => !alreadyParsed.contains(el.elementId))
      if (notYetParsed.nonEmpty) throw SerializedException(s"Open is empty but ${notYetParsed} elements were not parsed yet (${notYetParsed.map(_.elementId)}")
      else {
        val resList = elementsInOrder.map(el => alreadyParsed(el.elementId))
        val resMap = alreadyParsed ++ resList.map(el => el.elementId -> el).toMap
        (resList, resMap)
      }
    } else {
      val pass = open.foldLeft(ParsePass(expandedIds = expandedRegistryIds))(parseStep(alreadyParsed))
      if (pass.stillOpen.nonEmpty && pass.finished.isEmpty && pass.provided.isEmpty) {
        throw SerializedException(s"Iteration with no progress, likely because of a cyclic dependency, stop parsing! (still open: ${open.map(_.elementId)})")
      } else {
        parseAll(elementsInOrder, pass.stillOpen.toList ++ pass.provided, alreadyParsed ++ pass.finished, pass.expandedIds)
      }
    }
  }

  /** Provides an element's nested serializations the first time its ID is seen, then parses it if all its references are resolved. */
  private def parseStep(alreadyParsed: Map[ElementId, WorkbookElement])(pass: ParsePass, element: WorkbookElementSerializable): ParsePass = {
    val factory = factoryFor(element.elementType)
    val expanded =
      if pass.expandedIds.contains(element.elementId) then pass
      else pass.copy(
        provided = pass.provided ++ factory.serializedElementKeysThatContainOtherSerializations(element).flatMap(element.getElementsAsSerializableElement),
        expandedIds = pass.expandedIds + element.elementId)
    if (factory.idsRequiredForDeserialization(element).forall(alreadyParsed.contains)) {
      val parsed: WorkbookElement = factory.fromSerializedElement(element, alreadyParsed)
      expanded.copy(finished = expanded.finished + (parsed.elementId -> parsed))
    } else expanded.copy(stillOpen = expanded.stillOpen :+ element)
  }
}

trait WorkbookElementFactory[T <: WorkbookElement] {

  lazy val elementMapAndOrderForConstructorLike: Map[Int, Seq[VariableDisplayConfig]] =
    Map(0 -> List(VariableDisplayConfig("elementId", true)))

  def addElementsToSerialization(element: T): Map[String, ujson.Value] = Map.empty

  /** `element`'s ID and persisted type, without fields; the ID is never repeated among the fields. */
  protected def toFactoryBase(element: T): WorkbookElementSerializable =
    WorkbookElementSerializable(element.elementId, WorkbookElementFactory.persistedNameOf(element), Map.empty)

  /** This element alone; the elements it references are serialized beside it, once each (see [[SerializedWorkbook]]). */
  def toSerializableElement(element: T): WorkbookElementSerializable

  /** This element with the elements it references embedded, for the single-element text formats. */
  def toSelfContainedElement(element: T): WorkbookElementSerializable = {
    val res = toSerializableElement(element)
    res.copy(allConstructorFields = res.allConstructorFields ++ addElementsToSerialization(element))
  }

  def toStringConstructorLike(element: T): String = {
    val serialized = toSelfContainedElement(element)
    ConstructorLikeSerializer.serializeFields(
      elementMapAndOrderForConstructorLike,
      serialized.allConstructorFields + ("elementId" -> writeJs(serialized.elementId)),
      serialized.elementType
    )
  }

  def idsRequiredForDeserialization(element: WorkbookElementSerializable): Set[ElementId]

  def serializedElementKeysThatContainOtherSerializations(element: WorkbookElementSerializable): Set[String] = Set.empty

  def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): T

  def toSerializableElementUnsafe(element: WorkbookElement): WorkbookElementSerializable = {
    toSerializableElement(element.asInstanceOf[T])
  }

  def toSelfContainedElementUnsafe(element: WorkbookElement): WorkbookElementSerializable =
    toSelfContainedElement(element.asInstanceOf[T])

  def toStringConstructorLikeUnsafe(element: WorkbookElement): String =
    toStringConstructorLike(element.asInstanceOf[T])
}
