package it.evadid.workbook.interactions.programming

import it.evadid.vm.analysis.ProgramAnalysis
import it.evadid.vm.state.*
import it.evadid.core.util.io.JsonText
import it.evadid.workbook.interactions.gpt.chat.ChatParticipant
import it.evadid.core.util.crypto.ContentIdentity
import it.evadid.vm.execution.ProgramEntry
import it.evadid.vm.execution.ProgramRunRecord
import it.evadid.workbook.abstractions.{ElementId, StateReference}
import it.evadid.workbook.abstractions.annotation.AnnotationRecord
import it.evadid.workbook.session.{AllWorkbookInfo, SessionData, WorkbookConfig}
import it.evadid.workbook.interactions.slideshow.SlideshowState
import it.evadid.workbook.serialization.WorkbookElementReference
import it.evadid.core.util.io.serializer.DefaultSerializer.given
import it.evadid.core.datastructures.storage.{EvaDataCache, SyncCacheFunction}
import it.evadid.core.util.logging.derived.ConsoleLogger
import it.evadid.vm.conversion.layer.StructurePath
import upickle.default.*

import scala.concurrent.ExecutionContext
import it.evadid.workbook.session.user.{User, UserConfig}
import it.evadid.workbook.sync.SyncContext
import it.evadid.workbook.sync.model.InteractionHistoryJson
import java.time.Instant
import scala.util.Try

/** Data written by the version deployed for the GdP course (branch `DEPLOYED_FOR_GDP_DO_NOT_CHANGE`, commit 9df5fe916):
  * the single exception to the persisted-data policy. Each reader here runs only after the current reader of its record
  * failed. An answer is held unconverted, a [[PseudoProgrammingState]] of a [[GdpDeployedProgram.DeployedAnswer]] identified by the
  * fingerprint the deployed version derived from it, which its feedback references hash, so they find it directly. It
  * is converted only when the student asks (Eva's dialog, a save): the conversion pipeline
  * ([[it.evadid.vm.conversion.ProgrammingStateConverter.convert]]) reads its plain program text (Java's classes and
  * Python's module as that version joined them, Snap's project XML with its type headers as meta information) with its
  * libraries, so the program text is kept and the current construction decides its structure; a block program's tree
  * is read by the current tree codec, whose schema extends the deployed one. Reading it meanwhile (graders, runs) reads
  * that conversion. A run keeps its log ([[GdpDeployedProgram.programTrace]]), and its history names the main method it ran, the
  * program's start ([[annotation]]). Answers of other formats keep the reference that version's feedback uses
  * ([[writtenReference]], [[it.evadid.workbook.history.events.AnswerChangedEvent.gdpDeployedReference]]); a slideshow's
  * answer is the slide it showed ([[slideshowState]]). A message
  * names its author by JSON text inside a string ([[chatParticipant]]). A session file is continued in the current
  * definition of its workbook ([[session]]).
  */
object GdpDeployedData {
  /** Where a plain Run of a deployed answer starts, per answer: a history resolves its deployed runs ([[annotation]])
    * whenever it derives their answers' feedback.
    */
  private val starts = EvaDataCache[ProgrammingState, Option[StructurePath]](ConsoleLogger("GdP deployed runs"),
    SyncCacheFunction(ProgramAnalysis.startMain), capacity = Some(4096))

  /** The reference deployed feedback uses for an answer of another format the deployed version wrote as `json`, where
    * the current codec writes it otherwise, as `current`: that version named the answer by the key of its JSON as
    * written, which lists a set (a floor's people) in the order that version kept it, while the
    * current codecs write sets in one order. `None` where the two agree but for the order of object members, as for
    * every answer the current version wrote.
    */
  def writtenReference(json: ujson.Value, current: => ujson.Value): Option[StateReference] =
    Option.when(json != current)(deployedKey(json))

  // The deployed version's key of JSON: computed in the browser, whose number notation the canonical text follows.
  private def deployedKey(json: ujson.Value): StateReference = StateReference(ContentIdentity.key(json))

  /** `record`, which deployed feedback holds for its answer `answer` (as converted), with what that version did not
    * record: a run started at the program's start, the main method a plain Run starts at
    * ([[ProgramAnalysis.startMain]]); none for a program without main methods.
    */
  def annotation[A](record: AnnotationRecord[A], answer: Any): AnnotationRecord[A] = (record.value, answer) match {
    // The record's format determines its value's type.
    // Later runs of the same (unconverted) answer name their main method; a run without one is the deployed one's, or
    // one of a program without main methods, for which the start is none as well.
    case (trace: ProgramRunRecord.Console, state: PseudoProgrammingState) if GdpDeployedProgram.isDeployed(state) && trace.main.isEmpty =>
      record.copy(value = trace.copy(request = trace.request.copy(entry =
        ProgramEntry.Startup(starts.tryLoadingSync(state)(using ExecutionContext.global).get))).asInstanceOf[A])
    case _ => record
  }

  /** A slideshow answer `json` the deployed version wrote: its slides and the navigation recorded up to it
    * (`allPanels`, `events` of `oldPanel`, `newPanel` and `proceededAt`), read as the slide it showed, the latest
    * navigation's target, or its first slide before any. Each navigation wrote a new answer, so the history keeps every
    * slide shown, which [[it.evadid.workbook.interactions.slideshow.SlideshowGrader]] reads. `None` for any other JSON.
    */
  def slideshowState(json: ujson.Value): Option[SlideshowState] =
    Try(JsonText.read[DeployedSlideshow](json)).toOption.flatMap(deployed =>
      deployed.events.maxByOption(_.proceededAt).map(_.newPanel).orElse(deployed.allPanels.headOption)).map(SlideshowState(_))

  private final case class DeployedSlideshowEvent(oldPanel: WorkbookElementReference, newPanel: WorkbookElementReference,
      proceededAt: Instant) derives ReadWriter

  private final case class DeployedSlideshow(allPanels: Seq[WorkbookElementReference], events: Seq[DeployedSlideshowEvent])
    derives ReadWriter

  /** A deployed message author `json` (in chats and in the transcripts of LLM feedback): that version wrote its
    * [[ChatParticipant.BasicPerson]] as JSON text inside a string; `None` for any other JSON.
    */
  def chatParticipant(json: ujson.Value): Option[ChatParticipant] =
    json.strOpt.flatMap(text => Try(JsonText.read[ChatParticipant.BasicPerson](text)).toOption)

  /** A session file `json` the deployed version wrote, continued in the current definition of its workbook (`workbook`,
    * by its id; that version served the Monks workbook, `MonksWorkbook`): its histories (whose answers and runs this exception reads), user, configuration, open section and
    * durations. The deployed copy of the workbook's definition is not read: it defined exercises by the libraries and
    * test worlds of that version. `None` for any other file, or a workbook without a current definition.
    */
  def session(json: String, workbook: ElementId => Option[AllWorkbookInfo]): Option[SessionData] = Try {
    val saved = JsonText.parse(json)
    val info = saved("workbookInfo")
    workbook(ElementId(info("loadedWorkbook")("rootId").str)).map { current =>
      val section = info("config")("activeSection").objOpt.map(config => ElementId(config("rootId").str))
      SessionData(JsonText.read[Instant](saved("timestampStorage")),
        JsonText.read[Map[SyncContext, InteractionHistoryJson]](saved("knownUsageData")),
        JsonText.read[User](saved("userInfo")),
        JsonText.read[Option[UserConfig]](saved("userConfig")),
        AllWorkbookInfo(current.loadedWorkbook, WorkbookConfig(section.flatMap(id => current.loadedWorkbook.sections.find(_.elementId == id))),
          JsonText.read[Map[String, Double]](info("estimatedDurations"))))
    }
  }.toOption.flatten

}
