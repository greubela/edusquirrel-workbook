package it.evadid.workbook.abstractions

import it.evadid.core.util.io.{JsonText, ParsingContext}
import it.evadid.workbook.interactions.gpt.chat.MessengerModel
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.io.Serializer
import it.evadid.workbook.abstractions.scaffolding.AdditionalInfoLlmScaffolding
import it.evadid.workbook.interactions.blockchain.{Sha256Answer, SquareMiddleHashAnswer}
import it.evadid.workbook.interactions.mailbox.{MailboxGradingInfo, MailboxState}
import it.evadid.workbook.interactions.neuron.NeuronParameters
import it.evadid.workbook.interactions.programming.AdditionalProgrammingTestInfo
import it.evadid.workbook.interactions.programming.findLine.FindLineAnswer
import it.evadid.vm.state.{ProgrammingState, PseudoProgrammingState}
import it.evadid.workbook.interactions.programming.GdpDeployedData
import it.evadid.workbook.interactions.reorderExercise.ReorderInteractionState
import it.evadid.workbook.interactions.slideshow.SlideshowState
import it.evadid.workbook.interactions.table.TableAnswer
import it.evadid.workbook.interactions.flowChain.FlowChainAnswer
import it.evadid.workbook.interactions.clustering.PointGroupsAnswer
import it.evadid.workbook.interactions.imageMarks.ImageMarksAnswer
import it.evadid.workbook.interactions.text.UnicodeComparisonAnswer
import it.evadid.workbook.history.InteractionHistory
import it.evadid.workbook.history.events.*
import it.evadid.workbook.sync.UpdateImportance
import java.time.Instant
import it.evadid.workbook.abstractions.annotation.AnnotationFormat
import it.evadid.workbook.abstractions.feedback.{FeedbackRecord, FeedbackSource}
import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.core.util.io.serializer.{Persisted, PersistedNames}
import it.evadid.workbook.interactions.blockchain.TeachingChain
import it.evadid.workbook.interactions.compression.CompressionExperiment
import it.evadid.workbook.interactions.evacuation.{EvacuationExperiment, EvacuationFloorPlan, EvacuationFlowScenario}
import it.evadid.workbook.interactions.pixel.{BinaryPixelImage, PixelGuessingAnswer}
import it.evadid.workbook.interactions.sketch.SketchAnswer
import it.evadid.workbook.interactions.network.NetworkAnswer
import it.evadid.workbook.interactions.plot.PlotAnswer
import it.evadid.workbook.interactions.qr.QrCode
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction.ChoiceState
import it.evadid.workbook.interactions.assignment.AssignmentState
import it.evadid.core.util.crypto.ContentIdentity
import it.evadid.core.datastructures.storage.{EvaDataCache, SyncCacheFunction}
import it.evadid.core.util.logging.derived.ConsoleLogger
import upickle.default.*

import scala.concurrent.ExecutionContext
import scala.util.{Failure, Success, Try}

/** A workbook-independent, finite association of saved state, feedback and their codecs. */
sealed trait InteractionFormat extends Persisted {
  type InteractionStateType
  type GradingInfoType
  type ScaffoldingInfoType

  def codecs: InteractionFormat.Codecs[this.type]

  final def stateSerializer: Serializer[InteractionFormat.State[this.type]] = codecs.stateSerializer

  final def gradingInfoSerializer: Serializer[InteractionFormat.Grading[this.type]] = codecs.gradingInfoSerializer

  final def scaffoldingInfoSerializer: Serializer[InteractionFormat.Scaffolding[this.type]] = codecs.scaffoldingInfoSerializer

  final def historySerializer: Serializer[InteractionHistory[this.type]] = codecs.historySerializer

  /** The annotations its histories may hold; annotators of its interactions generate only these. */
  def annotationFormats: Seq[AnnotationFormat[?, ?]]
}

/** An answer as plain text, as an LLM reads it in a chat, and the programming language the learner works in, if any
  * (a Snap program is discussed as the Python it corresponds to, its language stays Snap).
  */
final case class PlainAnswer(text: String, language: Option[it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage])

object PlainAnswer {
  /** A program in the language it is discussed in ([[it.evadid.vm.state.ProgrammingState.discussedSource]]), labeled
    * where that is not the learner's, or where the workbook cannot read the draft: then only what is visibly unfinished
    * can be told from it.
    */
  def ofProgram(program: it.evadid.vm.state.ProgrammingState): PlainAnswer = {
    import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
    val (language, code) = it.evadid.vm.state.ProgrammingState.discussedSource(program)
    val unreadable = program.associatedLanguage match {
      case written@(Java | Python) => scala.util.Try(it.evadid.vm.conversion.ProgrammingStateConverter.source(code, written).unreadable.nonEmpty).getOrElse(true)
      case _ => false
    }
    val labels = Option.when(language != program.associatedLanguage)(s"${program.associatedLanguage.name} program, shown as ${language.name}") ++
      Option.when(unreadable)("the workbook cannot read this draft; describe only what is visibly unfinished and do not predict what it does")
    PlainAnswer(labels.map(label => s"($label)\n").mkString + code, Some(program.associatedLanguage))
  }
}

object InteractionFormat {
  type State[F <: InteractionFormat] = F match {case Typed[s, g, a] => s}
  type Grading[F <: InteractionFormat] = F match {case Typed[s, g, a] => g}
  type Scaffolding[F <: InteractionFormat] = F match {case Typed[s, g, a] => a}

  /** Only format definitions use three parameters; consumers carry the format singleton. An answer's fingerprint, the
    * reference its feedback uses ([[referenceOf]]), is the content key of the JSON its codec writes
    * ([[ContentIdentity.key]]): alike on every platform and in every run, as the codecs write sets and maps in one order
    * ([[it.evadid.core.util.io.serializer.DefaultSerializer.canonicalSet]]). It is kept per answer: a history fingerprints
    * the answers asked for ([[it.evadid.workbook.history.InteractionHistory.stateOf]]), a store those its strategy
    * selects, and each change of an answer makes a new history. `gdpDeployedReference` gives the reference
    * feedback uses for an answer that reading changed, from the answer's JSON as read and as the current codec writes
    * it, and nothing for other answers ([[GdpDeployedData.writtenReference]]): answers the version deployed for the GdP
    * course wrote, and programs naming libraries withdrawn since. `ownReference` gives an answer that names its
    * reference itself, which then needs no other: a
    * [[it.evadid.vm.state.PseudoProgrammingState]] its hash ([[programReference]]),
    * which for an answer of the deployed version is the reference its feedback uses.
    */
  sealed abstract class Typed[S: ReadWriter, G: ReadWriter, A: ReadWriter](val persistedName: String,
      annotations: => Seq[AnnotationFormat[S, ?]] = Nil,
      gdpDeployedReference: (ujson.Value, => ujson.Value) => Option[StateReference] = GdpDeployedData.writtenReference,
      ownReference: S => Option[StateReference] = (_: S) => None,
      plain: S => Option[PlainAnswer] = (_: S) => None) extends InteractionFormat {
    final lazy val annotationFormats: Seq[AnnotationFormat[?, ?]] = annotations
    final type InteractionStateType = S
    final type GradingInfoType = G
    final type ScaffoldingInfoType = A

    private def reference(state: S): StateReference = ownReference(state).getOrElse(StateReference(ContentIdentity.key(writeJs(state))))

    final lazy val codecs: Codecs[this.type] =
      new Codecs[this.type](this, summon[ReadWriter[S]], summon[ReadWriter[G]], summon[ReadWriter[A]],
        EvaDataCache[S, StateReference](ConsoleLogger(s"$persistedName fingerprints"), SyncCacheFunction(reference), capacity = Some(4096)),
        (json, state) => if ownReference(state).isDefined then None else gdpDeployedReference(json, writeJs(state)), plain)
  }

  /** The singleton value determines F. Scala does not preserve that equality when widening
    * a method argument, so the invariant codec is narrowed once at this boundary.
    */
  def codecsFor[F <: InteractionFormat](format: F): Codecs[F] =
    format.codecs.asInstanceOf[Codecs[F]]

  inline def instance[F <: InteractionFormat](using value: ValueOf[F]): F = value.value

  /** The hints of the scaffolder `scaffolder` refers to, of `format`. */
  def hintSource[F <: InteractionFormat](format: F, scaffolder: ScaffolderReference): FeedbackSource.Hint[Scaffolding[F]] =
    FeedbackSource.Hint(scaffolder)(using codecsFor(format).scaffoldingCodec)

  /** The assessments of the grader `grader` refers to, of `format`. */
  def gradingSource[F <: InteractionFormat](format: F, grader: GraderReference): FeedbackSource.Grading[Grading[F]] =
    FeedbackSource.Grading(grader)(using codecsFor(format).gradingCodec)

  /** `state` of `format` as plain text for an LLM's chat about it; `None` for formats without one, which have no chat. */
  def plainText[F <: InteractionFormat](format: F, state: State[F]): Option[PlainAnswer] = codecsFor(format).plainText(state)

  /** The reference saved feedback uses for `state` of `format`. */
  def referenceOf[F <: InteractionFormat](format: F, state: State[F]): StateReference = codecsFor(format).fingerprint(state)

  final class Codecs[F <: InteractionFormat](format: F,
      givenState: ReadWriter[State[F]], givenGrading: ReadWriter[Grading[F]], givenScaffolding: ReadWriter[Scaffolding[F]],
      fingerprints: EvaDataCache[State[F], StateReference], gdpDeployedReference: (ujson.Value, State[F]) => Option[StateReference],
      val plainText: State[F] => Option[PlainAnswer]) {
    /** The answer's fingerprint ([[referenceOf]]). */
    def fingerprint(state: State[F]): StateReference = fingerprints.tryLoadingSync(state)(using ExecutionContext.global).get

    private given stateRW: ReadWriter[State[F]] = givenState

    private given gradingRW: ReadWriter[Grading[F]] = givenGrading

    private given scaffoldingRW: ReadWriter[Scaffolding[F]] = givenScaffolding

    private given answerRW: ReadWriter[AnswerChangedEvent[F]] = macroRW

    private given restoredRW: ReadWriter[AnswerRestoredEvent[F]] = macroRW

    /** `state` as text to copy, in an envelope naming the format and the `task` (its interaction's element id):
      * `{"format", "task", "answer"}`. [[readAnswer]] reads it back.
      */
    def answerText(state: State[F], task: ElementId): String =
      JsonText.render(ujson.Obj("format" -> format.persistedName, "task" -> task.text, "answer" -> writeJs(state)))

    /** What `text` ([[answerText]]) holds for `task`: an answer of this task, an answer of another task in this format,
      * or none (other text, another format, or an answer this format cannot read).
      */
    def readAnswer(text: String, task: ElementId): CopiedAnswer[State[F]] =
      Try {
        val json = JsonText.parse(text)
        (json("format").str, json("task").str, json("answer"))
      }.toOption.filter(_._1 == format.persistedName).flatMap { (_, from, answer) =>
        Try(JsonText.read[State[F]](answer)).toOption.map(state =>
          if from == task.text then CopiedAnswer.ThisTask(state) else CopiedAnswer.OtherTask(state))
      }.getOrElse(CopiedAnswer.Unreadable)

    /** The codec of the format's hint data, which its hint sources carry ([[FeedbackSource.Hint]]). */
    val scaffoldingCodec: ReadWriter[Scaffolding[F]] = givenScaffolding

    /** The codec of the format's grading data, which its grading sources carry ([[FeedbackSource.Grading]]). */
    val gradingCodec: ReadWriter[Grading[F]] = givenGrading

    private given sourceRW: ReadWriter[FeedbackSource[?]] = FeedbackSource.codec(givenScaffolding, givenGrading)

    private given recordRW: ReadWriter[FeedbackRecord[?]] = FeedbackRecord.codec(sourceRW)

    private given feedbackRequestedRW: ReadWriter[FeedbackRequestedEvent[F]] = macroRW

    private given feedbackEndedRW: ReadWriter[FeedbackEndedEvent[F]] = macroRW

    private val taggedEventRW: ReadWriter[InteractionEvent[F]] = ReadWriter.merge(
      answerRW, restoredRW, feedbackRequestedRW, feedbackEndedRW)

    // Never create a new identity while decoding a saved event with a missing ID; EventId validates the format. A
    // field read as null leaves the event incomplete, which fails here, before a set of events compares it
    // ([[InteractionEvents.missingField]]). An answer written by the version deployed for the GdP course keeps the
    // reference its feedback uses.
    private given eventRW: ReadWriter[InteractionEvent[F]] = readwriter[ujson.Value].bimap[InteractionEvent[F]](
      event => writeJs(event)(using taggedEventRW),
      json => {
        require(json.obj.contains("eventId"), "Interaction event is missing its client-generated eventId")
        val decoded = JsonText.read[InteractionEvent[F]](json)(using taggedEventRW)
        InteractionEvents.requireComplete(decoded)
        val event = decoded match {
          case answer: AnswerChangedEvent[F] if answer.gdpDeployedReference.isEmpty =>
            answer.copy(gdpDeployedReference = gdpDeployedReference(json("newState"), answer.newState))
          case other => other
        }
        InteractionFormat.requireSupported(format, event)
        event
      })

    /** A saved history holds only its events; the format is the envelope's. Reads follow [[readHistory]] and leave
      * unreadable events out; [[it.evadid.workbook.sync.model.InteractionHistoryJson]] reports them.
      */
    given historyReadWriter: ReadWriter[InteractionHistory[F]] = readwriter[ujson.Value].bimap[InteractionHistory[F]](
      history => historyJson(history, _ => None), json => readHistory(json).history)

    /** The one rule for reading a history's JSON, step by step: its structure, an array of events under
      * `events.values`, fails the whole history; then each event is read on its own, and one that cannot be read is
      * left out with its error. Readable events that share an ID with other content fail the whole history
      * ([[InteractionEvents]]).
      */
    def readHistory(json: ujson.Value): ReadHistory[F] = {
      val written = json("events")("values").arr.toSeq
      val read = written.map(event => Try(ParsingContext("interaction event", JsonText.render(event))(JsonText.read[InteractionEvent[F]](event))))
      ReadHistory(InteractionHistory(format, InteractionEvents(read.collect { case Success(event) => event }.toSet)),
        read.collect { case Failure(error) => error })
    }

    /** The JSON [[historyReadWriter]] writes for `history`, with an event's JSON taken from `written` where it has it:
      * JSON this codec wrote for that event, as [[eventsOf]] finds it in a history it wrote.
      */
    def historyJson(history: InteractionHistory[F], written: EventId => Option[ujson.Value]): ujson.Value =
      ujson.Obj("events" -> ujson.Obj("values" -> ujson.Arr.from(history.events.values.iterator
        .map(event => written(event.eventId).getOrElse(writeJs(event))))))

    /** The JSON of each event of a history's JSON with its ID, in the order written. */
    def eventsOf(history: ujson.Value): Seq[(EventId, ujson.Value)] =
      history("events")("values").arr.toSeq.map(event => EventId(event("eventId").str) -> event)

    /** The JSON of a history of the events written as `events`, the inverse of [[eventsOf]]. */
    def historyOf(events: Iterable[ujson.Value]): ujson.Value = ujson.Obj("events" -> ujson.Obj("values" -> ujson.Arr.from(events)))

    val stateSerializer: Serializer[State[F]] = Serializer.fromUpickleJson
    val gradingInfoSerializer: Serializer[Grading[F]] = Serializer.fromUpickleJson
    val scaffoldingInfoSerializer: Serializer[Scaffolding[F]] = Serializer.fromUpickleJson
    val eventSerializer: Serializer[InteractionEvent[F]] = Serializer.fromUpickleJson
    val historySerializer: Serializer[InteractionHistory[F]] = Serializer.fromUpickleJson
  }

  /** A copied answer as [[Codecs.readAnswer]] reads it for a task. */
  enum CopiedAnswer[+S] {
    case ThisTask(state: S)
    case OtherTask(state: S)
    case Unreadable
  }

  /** A history read by [[Codecs.readHistory]], with the errors of the events it left out. */
  final case class ReadHistory[F <: InteractionFormat](history: InteractionHistory[F], unreadable: Seq[Throwable])

  /** Rejects an annotation event of a format that `format` does not list. */
  def requireSupported[F <: InteractionFormat](format: F, event: InteractionEvent[F]): Unit = event match {
    case sourced: SourcedFeedbackEvent[F] => sourced.source match {
      case FeedbackSource.Annotation(annotation) => require(format.annotationFormats.contains(annotation),
        s"${format.persistedName} holds no ${annotation.persistedName} annotations")
      case _: FeedbackSource.Hint[?] | _: FeedbackSource.Grading[?] => ()
    }
    case _ => ()
  }

  /** Programs can be run, statically or in Pyodide, each run an annotation (also those graders judge and the debugger's
    * run line by line), and tested, each test run an annotation that unit-test graders read.
    */
  private def programAnnotations: Seq[AnnotationFormat[ProgrammingState, ?]] =
    List(AnnotationFormat.ProgramRunFormat, AnnotationFormat.ProgramTestRunFormat)

  /** The reference feedback uses for a program answer that names it itself: a pseudo state's hash; `None` for states
    * whose fingerprint is the content key of their JSON.
    */
  def programReference(state: ProgrammingState): Option[StateReference] = state match {
    case pseudo: PseudoProgrammingState => Some(StateReference(pseudo.hash))
    case _ => None
  }

  case object TextInteractionFormat extends Typed[String, MessengerModel, AdditionalInfoLlmScaffolding]("TextInteractionFormat",
    plain = text => Some(PlainAnswer(text, None)))

  case object LabeledCheckboxInteractionFormat extends Typed[Boolean, Unit, Unit]("LabeledCheckboxInteractionFormat")

  case object ChoiceInteractionFormat extends Typed[ChoiceState, Unit, Unit]("ChoiceInteractionFormat")


  case object SqlCommandExerciseFormat extends Typed[String, Unit, Unit]("SqlCommandExerciseFormat")

  case object QrCodeInteractionFormat extends Typed[QrCode, Unit, Unit]("QrCodeInteractionFormat")

  case object BinaryPixelInteractionFormat extends Typed[BinaryPixelImage, Unit, Unit]("BinaryPixelInteractionFormat")

  case object PixelGuessingInteractionFormat extends Typed[PixelGuessingAnswer, Unit, Unit]("PixelGuessingInteractionFormat")

  case object LineSketchInteractionFormat extends Typed[SketchAnswer, Unit, Unit]("LineSketchInteractionFormat")

  case object CoordinatePlotInteractionFormat extends Typed[PlotAnswer, Unit, Unit]("CoordinatePlotInteractionFormat")

  case object MailboxFormat extends Typed[MailboxState, MailboxGradingInfo, Unit]("MailboxFormat")

  case object AnswerTableInteractionFormat extends Typed[TableAnswer, Unit, Unit]("AnswerTableInteractionFormat")

  case object FlowChainInteractionFormat extends Typed[FlowChainAnswer, Unit, Unit]("FlowChainInteractionFormat")

  case object ImageMarksInteractionFormat extends Typed[ImageMarksAnswer, Int, Unit]("ImageMarksInteractionFormat")

  case object PointGroupsInteractionFormat extends Typed[PointGroupsAnswer, Unit, Unit]("PointGroupsInteractionFormat")

  case object UnicodeComparisonInteractionFormat extends Typed[UnicodeComparisonAnswer, Unit, Unit]("UnicodeComparisonInteractionFormat") {
    val maxTextLength = 256
  }

  case object BlockchainInteractionFormat extends Typed[TeachingChain, Unit, Unit]("BlockchainInteractionFormat")

  case object Sha256InteractionFormat extends Typed[Sha256Answer, Unit, Unit]("Sha256InteractionFormat")

  case object SquareMiddleHashInteractionFormat extends Typed[SquareMiddleHashAnswer, Unit, Unit]("SquareMiddleHashInteractionFormat")

  case object ReorderInteractionFormat extends Typed[ReorderInteractionState, Unit, Unit]("ReorderInteractionFormat")

  case object AssignmentInteractionFormat extends Typed[AssignmentState, Int, Unit]("AssignmentInteractionFormat")

  case object SlideshowFormat extends Typed[SlideshowState, Unit, Unit]("SlideshowFormat")

  case object EvacuationConstructFloorInteractionFormat extends Typed[EvacuationFloorPlan, Unit, Unit]("EvacuationConstructFloorInteractionFormat")

  case object ThresholdNeuronInteractionFormat extends Typed[NeuronParameters, Unit, Unit]("ThresholdNeuronInteractionFormat")

  case object CompressionExperimentInteractionFormat extends Typed[CompressionExperiment, Unit, Unit]("CompressionExperimentInteractionFormat")


  case object ProgrammingExerciseFormat extends Typed[ProgrammingState, AdditionalProgrammingTestInfo, AdditionalInfoLlmScaffolding]("ProgrammingExerciseFormat", programAnnotations, ownReference = programReference,
    plain = program => Some(PlainAnswer.ofProgram(program)))

  case object EvacuationExperimentFormat extends Typed[EvacuationExperiment, Unit, Unit]("EvacuationExperimentFormat",
    annotations = Seq(AnnotationFormat.EvacuationGridRunFormat))

  /** evacuationFlow's graph scenario. */
  case object EvacuationFlowInteractionFormat extends Typed[EvacuationFlowScenario, Unit, Unit]("EvacuationFlowInteractionFormat",
    annotations = Seq(AnnotationFormat.EvacuationFlowResultFormat))

  /** The network trainer's network, kept as NetVisard's text file ([[it.evadid.workbook.interactions.network.NetVisardFormat]]). */
  case object NetworkTrainingInteractionFormat extends Typed[NetworkAnswer, Unit, Unit]("NetworkTrainingInteractionFormat")

  /** The statement chosen as the one drawing a highlighted line. */
  case object FindLineInteractionFormat extends Typed[FindLineAnswer, Unit, Unit]("FindLineInteractionFormat")

  /** Whether the predicted program was run. */
  case object PredictRunInteractionFormat extends Typed[Boolean, Unit, Unit]("PredictRunInteractionFormat")

  /** Every format, as the compiler finds them. */
  lazy val registry: PersistedNames[InteractionFormat] = PersistedNames.ofSealed[InteractionFormat]

  /** The format named `name`; a name the version deployed for the GdP course wrote for a format merged since is read
    * as the current one ([[GdpDeployedData.format]]).
    */
  def fromName(name: String): InteractionFormat =
    registry.find(name).orElse(GdpDeployedData.format(name)).getOrElse(registry.read(name))

  given ReadWriter[InteractionFormat] = readwriter[String].bimap(_.persistedName, fromName)
}
