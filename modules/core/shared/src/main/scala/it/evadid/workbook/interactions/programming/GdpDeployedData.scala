package it.evadid.workbook.interactions.programming

import it.evadid.vm.state.*
import it.evadid.core.util.io.JsonText
import it.evadid.core.util.crypto.ContentIdentity
import it.evadid.workbook.abstractions.{ElementId, InteractionFormat, StateReference, WorkbookId}
import it.evadid.workbook.interactions.assignment.AssignmentState
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction.ChoiceState
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.interactions.reorderExercise.ReorderInteractionState
import it.evadid.workbook.session.{AllWorkbookInfo, SessionData}
import it.evadid.workbook.interactions.slideshow.SlideshowState
import it.evadid.workbook.serialization.WorkbookElementReference
import it.evadid.core.util.io.serializer.DefaultSerializer.given
import upickle.default.*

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
  * that conversion. Its runs, saved as feedback events of that version, are not read. Answers of other formats keep the reference that version's feedback uses
  * ([[writtenReference]], [[it.evadid.workbook.history.events.AnswerChangedEvent.gdpDeployedReference]]); a slideshow's
  * answer is the slide it showed ([[slideshowState]]). Its reorder histories name the formats merged
  * since ([[format]]), their answers list items beside the order ([[reorderState]]); its matching, scale and sorting histories name the
  * formats merged into assignments, their answers keep attempt counts ([[assignmentState]]); a choice's answer holds whole options ([[choiceState]]). A session file is continued in the current
  * definition of its workbook ([[session]]).
  */
object GdpDeployedData {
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

  /** The current format of a format name the deployed version wrote for a format merged since: every program is
    * [[InteractionFormat.ProgrammingExerciseFormat]], both reorder formats
    * are [[InteractionFormat.ReorderInteractionFormat]] (answers read by [[reorderState]]), matching, scale and both
    * sorting formats [[InteractionFormat.AssignmentInteractionFormat]] (answers read by [[assignmentState]]).
    */
  def format(name: String): Option[InteractionFormat] = name match {
    case "TurtleRecreateShapeInteractionFormat" | "ProgrammingExerciseWithLlmScaffoldingAndGrading" => Some(InteractionFormat.ProgrammingExerciseFormat)
    case "ReorderCodeInteractionFormat" | "ReorderMapIdInteractionFormat" => Some(InteractionFormat.ReorderInteractionFormat)
    case "MatchingInteractionFormat" | "LikertScaleInteractionFormat" | "SortingInteractionFormat" | "SortingReasonInteractionFormat" =>
      Some(InteractionFormat.AssignmentInteractionFormat)
    case _ => None
  }

  /** A reorder answer `json` the deployed version wrote, with its items, correct order and item type beside the order
    * (`currentOrder`): read as that order. `None` for any other JSON.
    */
  def reorderState(json: ujson.Value): Option[ReorderInteractionState] =
    json.objOpt.flatMap(_.get("currentOrder")).flatMap(order => Try(JsonText.read[Seq[Int]](order)).toOption).map(ReorderInteractionState(_))

  /** A choice's answer as that version wrote it, events in order that each (un)selected a whole option
    * (`{"content": …, "gradingForChoice": …}`): the contents selected after the last of them.
    */
  def choiceState(json: ujson.Value): Option[ChoiceState] = Try {
    ChoiceState(json("selectionEvents").arr.toSeq.sortBy(event => JsonText.read[Instant](event("timestamp"))).foldLeft(Set.empty[WorkbookContent]) { (selected, event) =>
      val option = JsonText.read[WorkbookContent](event("selected")("content"))
      if event.obj.get("isSelected").forall(_.bool) then selected + option else selected - option
    })
  }.toOption

  /** An assignment answer `json` the deployed version wrote: a matching or scale answer (`selectedRightIndicesByLeftIndex`)
    * or a sorting answer (`placedFieldIndexByItem`, with `reasonsByItem` where it asked for reasons) beside its attempt
    * counts, which are not read. `None` for any other JSON.
    */
  def assignmentState(json: ujson.Value): Option[AssignmentState] = json.objOpt.flatMap { fields =>
    fields.get("selectedRightIndicesByLeftIndex").orElse(fields.get("placedFieldIndexByItem"))
      .flatMap(categories => Try(JsonText.read[Seq[Option[Int]]](categories)).toOption)
      .map(AssignmentState(_, fields.get("reasonsByItem").flatMap(reasons => Try(JsonText.read[Seq[String]](reasons)).toOption).getOrElse(Nil)))
  }

  /** A session file `json` the deployed version wrote, continued in the current definition of its workbook (`workbook`,
    * by its id; that version served the Monks workbook, `MonksWorkbook`): its histories (whose answers and runs this exception reads), user, configuration, open section and
    * durations. The deployed copy of the workbook's definition is not read: it defined exercises by the libraries and
    * test worlds of that version. A current file whose stored definition does not read (an element type the registry
    * does not know) continues the same way. `None` for any other file, or a workbook without a current definition.
    */
  def session(json: String, workbook: WorkbookId => Option[AllWorkbookInfo]): Option[SessionData] = Try {
    val saved = JsonText.parse(json)
    val info = saved("workbookInfo")
    workbook(WorkbookId(info("loadedWorkbook")("rootId").str)).map { current =>
      val section = info("config")("activeSection").objOpt.map(config => ElementId(config("rootId").str))
      SessionData(JsonText.read[Instant](saved("timestampStorage")),
        JsonText.read[Map[SyncContext, InteractionHistoryJson]](saved("knownUsageData")),
        JsonText.read[User](saved("userInfo")),
        JsonText.read[Option[UserConfig]](saved("userConfig")),
        current.continuing(section, JsonText.read[Map[String, Double]](info("estimatedDurations"))))
    }
  }.toOption.flatten

}
