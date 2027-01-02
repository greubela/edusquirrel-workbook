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
import it.evadid.core.util.io.ParsingContext
import it.evadid.workbook.elements.display.UnreadableElement
import scala.util.Try
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}
import it.evadid.workbook.elements.display.{ColumnPanel, ContentDisplay, CollapsibleInstructionElement, LabeledWorkbookElement, WorkbookSubmissionElement}
import it.evadid.workbook.interactions.qr.CreateQrCodeInteraction
import it.evadid.workbook.interactions.basic.{LabeledCheckboxInteraction, NumberInteraction, TextInteraction}
import it.evadid.workbook.elements.display.{MailPreview, MailSortingSolution, SketchDownload}
import it.evadid.workbook.interactions.sql.SqlCommandExercise
import it.evadid.workbook.interactions.reorderExercise.ReorderInteraction
import it.evadid.workbook.interactions.assignment.AssignmentInteraction
import it.evadid.workbook.interactions.programming.findLine.FindLineProgrammingExercise
import it.evadid.workbook.interactions.slideshow.*
import it.evadid.workbook.elements.structure.{ExerciseContainer, ExerciseGroup, ExerciseSelection, LevelVariants, Workbook, WorkbookSection}
import it.evadid.workbook.interactions.mailbox.MailboxInteraction
import upickle.default
import upickle.default.*

import scala.annotation.tailrec
import it.evadid.workbook.interactions.choice.*
import it.evadid.workbook.interactions.neuron.ThresholdNeuronInteraction
import it.evadid.workbook.interactions.network.NetworkTrainingInteraction
import it.evadid.workbook.interactions.table.AnswerTableInteraction
import it.evadid.workbook.interactions.flowChain.FlowChainInteraction
import it.evadid.workbook.interactions.predictRun.PredictRunInteraction
import it.evadid.workbook.interactions.clustering.PointGroupsInteraction
import it.evadid.workbook.interactions.imageMarks.ImageMarksInteraction
import it.evadid.workbook.interactions.plot.CoordinatePlotInteraction
import it.evadid.workbook.interactions.pixel.{BinaryPixelInteraction, PixelGuessingInteraction}
import it.evadid.workbook.interactions.sketch.LineSketchInteraction
import it.evadid.workbook.interactions.blockchain.SquareMiddleHashInteraction
import it.evadid.workbook.interactions.blockchain.Sha256Interaction
import it.evadid.workbook.interactions.blockchain.BlockchainInteraction
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.*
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

    override def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): Either[SerializedException, T] =
      finishDeserialization(element)

    def finishSerialization(baseElement: WorkbookElementSerializable, infoElement: T): WorkbookElementSerializable

    def finishDeserialization(element: WorkbookElementSerializable): Either[SerializedException, T]
  }

  trait NoContentElementFactory[T <: WorkbookElement] extends SimpleWorkbookElementFactory[T] {
    override protected val constructorFieldOrder: Seq[String] = List("elementId")

    override def finishSerialization(baseElement: WorkbookElementSerializable, infoElement: T): WorkbookElementSerializable = baseElement

    override def finishDeserialization(element: WorkbookElementSerializable): Either[SerializedException, T] = Right(callConstructor(element.elementId))

    def callConstructor(elementId: ElementId): T
  }

  trait SingleContentElementFactory[T <: WorkbookElement] extends SimpleWorkbookElementFactory[T] {
    override protected val constructorFieldOrder: Seq[String] = List("elementId", "content")

    def readContent(infoElement: T): LanguageMapContentId

    override def finishSerialization(baseElement: WorkbookElementSerializable, infoElement: T): WorkbookElementSerializable =
      baseElement.withElementAddedAs("content", readContent(infoElement))

    override def finishDeserialization(element: WorkbookElementSerializable): Either[SerializedException, T] =
      element.getElementAs[LanguageMapContentId]("content").map(finishDeserialization(element.elementId, _))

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
    override def idsRequiredForDeserialization(element: WorkbookElementSerializable): Either[SerializedException, Set[ElementId]] = Right(Set())

    override def serializedElementKeysThatContainOtherSerializations(element: WorkbookElementSerializable): Set[String] = Set()

    override def addElementsToSerialization(element: T): Map[String, ujson.Value] = Map()
  }

  /** A persisted element type: saved elements name their factory by `persistedName` in `elementType`. */
  final case class ElementType(persistedName: String, factory: WorkbookElementFactory[? <: WorkbookElement]) extends Persisted

  /** Every element type; element classes are not sealed, so the list is kept here. */
  lazy val registry: PersistedNames[ElementType] = PersistedNames(List(
    ElementType("ColumnPanel", ColumnPanel.factory),
    ElementType("ExerciseGroup", ExerciseGroup.factory),
    ElementType("CompressionExperimentInteraction", CompressionExperimentInteraction.factory),
    ElementType("CreateQrCodeInteraction", CreateQrCodeInteraction.factory),
    ElementType("MailboxInteraction", MailboxInteraction.factory),
    ElementType("WorkbookContentChoiceInteraction", WorkbookContentChoiceInteraction.factory),
    ElementType("AnswerTableInteraction", AnswerTableInteraction.factory),
    ElementType("FlowChainInteraction", FlowChainInteraction.factory),
    ElementType("ImageMarksInteraction", ImageMarksInteraction.factory),
    ElementType("PointGroupsInteraction", PointGroupsInteraction.factory),
    ElementType("CoordinatePlotInteraction", CoordinatePlotInteraction.factory),
    ElementType("BinaryPixelInteraction", BinaryPixelInteraction.factory),
    ElementType("PixelGuessingInteraction", PixelGuessingInteraction.factory),
    ElementType("LineSketchInteraction", LineSketchInteraction.factory),
    ElementType("SquareMiddleHashInteraction", SquareMiddleHashInteraction.factory),
    ElementType("Sha256Interaction", Sha256Interaction.factory),
    ElementType("BlockchainInteraction", BlockchainInteraction.factory),
    ElementType("EvacuationSimulationInteraction", EvacuationSimulationInteraction.factory),
    ElementType("EvacuationConstructFloorInteraction", EvacuationConstructFloorInteraction.factory),
    ElementType("EvacuationFlowInteraction", EvacuationFlowInteraction.factory),
    ElementType("UnicodeComparisonInteraction", UnicodeComparisonInteraction.factory),
    ElementType("ThresholdNeuronInteraction", ThresholdNeuronInteraction.factory),
    ElementType("NetworkTrainingInteraction", NetworkTrainingInteraction.factory),
    ElementType("Workbook", Workbook.factory),
    ElementType("LabeledWorkbookElement", LabeledWorkbookElement.factory),
    ElementType("CollapsibleInstructionElement", CollapsibleInstructionElement.factory),
    ElementType("ContentDisplay", ContentDisplay.factory),
    ElementType("WorkbookSubmissionElement", WorkbookSubmissionElement.factory),
    ElementType("TextInteraction", TextInteraction.factory),
    ElementType("LabeledCheckboxInteraction", LabeledCheckboxInteraction.factory),
    ElementType("NumberInteraction", NumberInteraction.factory),
    ElementType("SketchDownload", SketchDownload.factory),
    ElementType("MailPreview", MailPreview.factory),
    ElementType("MailSortingSolution", MailSortingSolution.factory),
    ElementType("ReorderInteraction", ReorderInteraction.factory),
    ElementType("AssignmentInteraction", AssignmentInteraction.factory),
    ElementType("WorkbookSection", WorkbookSection.factory),
    ElementType("ExerciseContainer", ExerciseContainer.factory),
    ElementType("ExerciseSelection", ExerciseSelection.factory),
    ElementType("LevelVariants", LevelVariants.factory),
    ElementType("Slideshow", Slideshow.factory),
    ElementType("SqlCommandExercise", SqlCommandExercise.factory),
    ElementType("ProgrammingExercise", ProgrammingExercise.factory),
    ElementType("ProgrammingExerciseStage", ProgrammingExerciseStage.factory),
    ElementType("FindLineProgrammingExercise", FindLineProgrammingExercise.factory),
    ElementType("PredictRunInteraction", PredictRunInteraction.factory)
  ))

  private lazy val byFactory: Map[WorkbookElementFactory[? <: WorkbookElement], ElementType] = registry.all.map(entry => entry.factory -> entry).toMap

  /** The persisted type name of `element`, taken from the registry; an unreadable element's is the one it was saved as. */
  def persistedNameOf(element: WorkbookElement): String = element match {
    case unreadable: UnreadableElement => unreadable.entry.elementType
    case _ => byFactory.get(element.associatedFactory).map(_.persistedName)
      .getOrElse(throw SerializedException(s"No persisted type registered for WorkbookElement ${element.elementId}"))
  }

  private[workbook] def factoryFor(elementType: String): WorkbookElementFactory[? <: WorkbookElement] = registry.read(elementType).factory

  /** `element` read, an [[UnreadableElement]] where it cannot be ([[parseAll]]). */
  def parse(element: WorkbookElementSerializable, knownElements: Map[ElementId, WorkbookElement] = Map()): WorkbookElement =
    parseAllAsMap(List(element), knownElements)(element.elementId)

  /** The elements of `elementsInOrder`, read in that order ([[parseAllAsMap]]). */
  def parseAll(elementsInOrder: Seq[WorkbookElementSerializable], knownElements: Map[ElementId, WorkbookElement] = Map()): Seq[WorkbookElement] = {
    val parsed = parseAllAsMap(elementsInOrder, knownElements)
    elementsInOrder.map(element => parsed(element.elementId))
  }

  /** Every element of `elementsInOrder` and of the serializations nested in them, by ID; an element is read once the
    * elements it references are. Reading goes as far as it can: an element that cannot be read becomes an
    * [[UnreadableElement]] with its failure: an unknown type, a malformed field, a reference to a missing entry or into
    * a cycle, or one to an element of a type its place does not take, such as an unreadable one where a section or
    * exercise belongs.
    */
  def parseAllAsMap(elementsInOrder: Seq[WorkbookElementSerializable], knownElements: Map[ElementId, WorkbookElement] = Map()): Map[ElementId, WorkbookElement] =
    parseAll(elementsInOrder, knownElements, elementsInOrder.map(element => element.elementId -> element).toMap, Set.empty[ElementId])

  /** The outcome of one pass over the open elements. */
  private final case class ParsePass(
      finished: Map[ElementId, WorkbookElement] = Map.empty,
      stillOpen: Vector[WorkbookElementSerializable] = Vector.empty,
      provided: Vector[WorkbookElementSerializable] = Vector.empty,
      expandedIds: Set[ElementId]
  )

  @tailrec
  private def parseAll(
      open: Seq[WorkbookElementSerializable],
      alreadyParsed: Map[ElementId, WorkbookElement],
      entries: Map[ElementId, WorkbookElementSerializable],
      expandedRegistryIds: Set[ElementId]
  ): Map[ElementId, WorkbookElement] =
    if (open.isEmpty) alreadyParsed
    else {
      val pass = open.foldLeft(ParsePass(expandedIds = expandedRegistryIds))(parseStep(alreadyParsed, entries))
      val known = entries ++ pass.provided.map(element => element.elementId -> element)
      if (pass.stillOpen.nonEmpty && pass.finished.isEmpty && pass.provided.isEmpty) {
        val stuck = blocking(pass.stillOpen, alreadyParsed)
        val unreadableOnes = pass.stillOpen.collect { case element if stuck.contains(element.elementId) =>
          element.elementId -> unreadable(element, known, SerializedException(
            s"References missing or cyclic elements (${stuck(element.elementId).map(_.text).mkString(", ")})"))
        }
        parseAll(pass.stillOpen.filterNot(element => stuck.contains(element.elementId)), alreadyParsed ++ unreadableOnes, known, pass.expandedIds)
      } else parseAll(pass.stillOpen ++ pass.provided, alreadyParsed ++ pass.finished, known, pass.expandedIds)
    }

  /** Among elements that wait for references that no pass reads, those that block the others, with the IDs they wait
    * for: those that reference a missing entry, else the members of a cycle. The elements that only wait for them are
    * read once they are unreadable, so that a placeholder spreads no further than its place requires.
    */
  private def blocking(waitingElements: Seq[WorkbookElementSerializable], alreadyParsed: Map[ElementId, WorkbookElement]): Map[ElementId, Set[ElementId]] = {
    val waiting = waitingElements.map(element => element.elementId -> registry.find(element.elementType).toRight(())
      .flatMap(_.factory.idsRequiredForDeserialization(element)).getOrElse(Set.empty[ElementId]).filterNot(alreadyParsed.contains)).toMap

    @tailrec
    def reaches(pending: List[ElementId], seen: Set[ElementId], target: ElementId): Boolean = pending match {
      case Nil => false
      case id :: _ if id == target => true
      case id :: rest if seen.contains(id) => reaches(rest, seen, target)
      case id :: rest => reaches(waiting.getOrElse(id, Set.empty).toList ++ rest, seen + id, target)
    }

    val missing = waiting.filter((_, ids) => ids.exists(id => !waiting.contains(id)))
    if missing.nonEmpty then missing else waiting.filter((id, ids) => reaches(ids.toList, Set.empty, id))
  }

  /** Provides an element's nested serializations the first time its ID is seen, then reads it if all its references are
    * read; an element that cannot be read becomes unreadable.
    */
  private def parseStep(alreadyParsed: Map[ElementId, WorkbookElement], entries: Map[ElementId, WorkbookElementSerializable])(
      pass: ParsePass, element: WorkbookElementSerializable): ParsePass = {
    val read = for {
      factory <- registry.find(element.elementType).map(_.factory)
        .toRight(SerializedException(s"Unknown element type '${element.elementType}'"))
      nested <- if pass.expandedIds.contains(element.elementId) then Right(Nil)
      else WorkbookElementSerializable.all(factory.serializedElementKeysThatContainOtherSerializations(element).toSeq
        .map(element.getElementsAsSerializableElement)).map(_.flatten)
      required <- factory.idsRequiredForDeserialization(element)
      parsed <- if required.forall(alreadyParsed.contains) then constructed(factory, element, alreadyParsed).map(Some(_)) else Right(None)
    } yield (nested, parsed)
    read match {
      case Left(error) => pass.copy(finished = pass.finished + (element.elementId -> unreadable(element, entries, error)))
      case Right((nested, parsed)) =>
        val expanded = pass.copy(provided = pass.provided ++ nested, expandedIds = pass.expandedIds + element.elementId)
        parsed.fold(expanded.copy(stillOpen = expanded.stillOpen :+ element))(done =>
          expanded.copy(finished = expanded.finished + (done.elementId -> done)))
    }
  }

  /** `element` read by `factory`. A constructor guards its invariants by throwing; for saved data that is a reason it
    * cannot be read like any other.
    */
  private def constructed(factory: WorkbookElementFactory[? <: WorkbookElement], element: WorkbookElementSerializable,
      alreadyParsed: Map[ElementId, WorkbookElement]): Either[SerializedException, WorkbookElement] =
    Try(factory.fromSerializedElement(element, alreadyParsed)).toEither.left
      .map(error => SerializedException(s"Cannot construct workbook element '${element.elementId}': ${ParsingContext.reason(error)}", error))
      .flatten

  /** `element` unreadable for `error`, with the saved entries it references, those they reference in turn included. */
  private def unreadable(element: WorkbookElementSerializable, entries: Map[ElementId, WorkbookElementSerializable],
      error: SerializedException): UnreadableElement = {
    @tailrec
    def reached(pending: List[ElementId], found: Map[ElementId, WorkbookElementSerializable]): Seq[WorkbookElementSerializable] = pending match {
      case Nil => found.values.toSeq
      case id :: rest if id == element.elementId || found.contains(id) => reached(rest, found)
      case id :: rest => entries.get(id) match {
        case Some(entry) => reached(entry.referencedIds.toList ++ rest, found.updated(id, entry))
        case None => reached(rest, found)
      }
    }

    UnreadableElement(element, reached(element.referencedIds.toList, Map.empty))(error)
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

  /** The IDs of the elements `element` references, which are read before it. */
  def idsRequiredForDeserialization(element: WorkbookElementSerializable): Either[SerializedException, Set[ElementId]]

  def serializedElementKeysThatContainOtherSerializations(element: WorkbookElementSerializable): Set[String] = Set.empty

  /** `element` read, its references resolved among `parsedElements`; a failure says why it cannot be read. */
  def fromSerializedElement(element: WorkbookElementSerializable, parsedElements: Map[ElementId, WorkbookElement]): Either[SerializedException, T]

  def toSerializableElementUnsafe(element: WorkbookElement): WorkbookElementSerializable = {
    toSerializableElement(element.asInstanceOf[T])
  }

  def toSelfContainedElementUnsafe(element: WorkbookElement): WorkbookElementSerializable =
    toSelfContainedElement(element.asInstanceOf[T])

  def toStringConstructorLikeUnsafe(element: WorkbookElement): String =
    toStringConstructorLike(element.asInstanceOf[T])
}
