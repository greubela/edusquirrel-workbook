package it.evadid.homepage.webElements.review

import it.evadid.core.util.io.Spreadsheet
import it.evadid.workbook.abstractions.ElementId

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.file.LoadedFile
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.time.InfoUtil
import it.evadid.core.util.io.zip.ZipArchive
import it.evadid.homepage.control.model.FullInfo
import it.evadid.workbook.review.*
import it.evadid.workbook.sync.model.InteractionHistoryJson

import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.NonFatal
import scala.util.Success

/** The review page's state: the submissions read so far, all of one workbook with a [[ReviewScheme]] (the first file
  * read decides which), the files they were read from, the reviewer's decisions and position, and what is being read or
  * graded again. Submissions are reviewed against the current definition of their workbook; the answers
  * [[ReviewScheme.regrade]] names are graded again, one after the other in the order their files were read, while
  * further files are read. A review saved to continue it later ([[ReviewArchive]]) reads as its files with its decisions
  * and the gradings it saved.
  */
final class SubmissionReviewState(fullInfo: FullInfo) {

  import SubmissionReviewState.*

  private given ExecutionContext = ExecutionContext.global

  val workbook: Var[Option[ReviewedWorkbook]] = Var(None)
  val submissions: Var[Vector[ReviewedSubmission]] = Var(Vector.empty)
  /** The loaded files submissions were read from, by name, in the order they were loaded. */
  private val files: Var[Vector[(String, Array[Byte])]] = Var(Vector.empty)
  val decisions: Var[ReviewDecisions] = Var(ReviewDecisions.empty)
  val position: Var[ReviewPosition] = Var(ReviewPosition(0, 0))
  val problems: Var[Vector[ReviewProblem]] = Var(Vector.empty)
  /** Files being read. */
  val reading: Var[Int] = Var(0)
  /** Answers being graded again or waiting for it, by submission and interaction. */
  val regrading: Var[Set[(String, ElementId)]] = Var(Set.empty)
  /** The end of the regrading queued so far; regrading a further submission starts after it. */
  private val regradeQueue: Var[Future[Unit]] = Var(Future.unit)

  val criteria: Signal[Vector[ReviewCriterion]] = workbook.signal.map(_.fold(Vector.empty)(_.scheme.criteria.toVector))

  /** The positions no scheme and no reviewer decided, submission by submission. */
  val open: Signal[Vector[ReviewPosition]] = Signal.combine(submissions.signal, decisions.signal).map(ReviewNavigation.openPositions)
  /** Whether marking a criterion met or not moves on to the next open position. */
  val toNextOpenAfterMarking: Var[Boolean] = Var(false)

  // ---- navigation

  def moveSubmission(by: Int): Unit =
    position.update(current => current.copy(submission = ReviewNavigation.moved(current.submission, by, submissions.now().size)))

  def moveCriterion(by: Int): Unit = position.update(current =>
    current.copy(criterion = ReviewNavigation.moved(current.criterion, by, workbook.now().fold(0)(_.scheme.criteria.size))))

  def select(to: ReviewPosition): Unit = position.set(to)

  /** Moves to the next of `openPositions` ([[ReviewNavigation.nextOpen]]). */
  def toNextOpen(openPositions: Vector[ReviewPosition]): Unit =
    ReviewNavigation.nextOpen(position.now(), openPositions).foreach(position.set)

  // ---- decisions

  /** Marks `criterion` of `submission` met or not, or leaves it to the scheme again (`None`); a mark moves on to the
    * next open position if the reviewer chose so ([[toNextOpenAfterMarking]]).
    */
  def mark(submission: String, criterion: String, met: Option[Boolean]): Unit = {
    decisions.update(_.marked(submission, criterion, met))
    if met.isDefined && toNextOpenAfterMarking.now() then toNextOpen(ReviewNavigation.openPositions(submissions.now(), decisions.now()))
  }

  def note(submission: String, text: String): Unit = decisions.update(_.noted(submission, text))

  // ---- downloads

  /** The review as a spreadsheet: `ods`, else CSV; labels in the current language. */
  def download(ods: Boolean): Unit = workbook.now().foreach { reviewed =>
    val rows = ReviewSheet.rows(reviewed.scheme, submissions.now(), decisions.now(), fullInfo.signals.texts.now().text)
    val name = InfoUtil.downloadName("review " + reviewed.workbookId)
    if ods then fullInfo.contentControl.downloadToDisc.downloadFile(name + ".ods", Spreadsheet.ods(rows, ReviewSheet.sheetName, ReviewSheet.headerRows, Instant.now()))
    else fullInfo.contentControl.downloadToDisc.downloadFile(name + ".csv", Spreadsheet.csv(rows))
  }

  /** The review so far as a [[ReviewArchive]], to continue it later by loading it again. */
  def save(): Unit = workbook.now().foreach { reviewed =>
    val regraded = submissions.now().flatMap(current => current.regradedHistories.map((id, history) => (current.key, id) -> history)).toMap
    val name = InfoUtil.downloadName("review " + reviewed.workbookId) + ".zip"
    fullInfo.contentControl.downloadToDisc.downloadFile(name, ReviewArchive(files.now(), decisions.now(), regraded).write(Instant.now()))
  }

  // ---- reading

  /** Reads `files` one after the other: session files, ZIP archives of them (also nested, as the submission archive
    * mails attach each session as `.eva.zip`), and saved reviews ([[ReviewArchive]]).
    */
  def load(files: Seq[LoadedFile]): Future[Unit] = sequentially(files) { file =>
    reading.update(_ + 1)
    loadFile(file.description.filenameWithExtension, file.data, Map.empty).map(_ => reading.update(_ - 1))
  }

  private def sequentially[A](items: Seq[A])(each: A => Future[Unit]): Future[Unit] =
    items.foldLeft(Future.unit)((previous, item) => previous.flatMap(_ => each(item)))

  /** A loaded file: a saved review's files, read with the gradings it saved, and its decisions; another file is read
    * and kept for saving if it held a submission.
    */
  private def loadFile(fileName: String, bytes: Array[Byte], saved: Map[(String, ElementId), InteractionHistoryJson]): Future[Unit] =
    ReviewArchive.read(bytes, ReviewReading.ArchiveLimits).flatMap {
      case Some(review) => sequentially(review.files)((name, content) => loadFile(name, content, review.regraded))
        .map(_ => decisions.update(current => ReviewDecisions(current.marks ++ review.decisions.marks, current.notes ++ review.decisions.notes)))
      case None => loadBytes(fileName, bytes, saved).map(read => if read > 0 then files.update(_ :+ (fileName -> bytes)))
    }.recover(failed(fileName, ()))

  /** Reads the submissions `bytes` holds and returns how many. */
  private def loadBytes(fileName: String, bytes: Array[Byte], saved: Map[(String, ElementId), InteractionHistoryJson]): Future[Int] = {
    val loaded =
      if ReviewReading.isArchive(fileName) then Future.fromTry(ZipArchive.entries(bytes, ReviewReading.ArchiveLimits).toTry).flatMap(entries =>
        entries.filter(entry => ReviewReading.holdsSubmissions(entry.path))
          .foldLeft(Future.successful(0))((before, entry) => before.flatMap(count =>
            ZipArchive.content(entry).flatMap(loadBytes(entry.path, _, saved)).recover(failed(entry.path, 0)).map(_ + count))))
      else Future(read(fileName, bytes).map(queueRegrade(_, saved)).size)
    loaded.recover(failed(fileName, 0))
  }

  private def failed[A](fileName: String, instead: A): PartialFunction[Throwable, A] = {
    case NonFatal(error) =>
      problems.update(_ :+ ReviewProblem.unreadable(fileName, error))
      instead
  }

  /** The submission `bytes` holds ([[ReviewReading.read]]), added under `fileName` (replacing one read before); `None`
    * if it is not reviewed.
    */
  private def read(fileName: String, bytes: Array[Byte]): Option[ReviewedSubmission] =
    ReviewReading.read(fileName, bytes, workbook.now()) match {
      case Left(problem) =>
        problems.update(_ :+ problem)
        None
      case Right((reviewedWorkbook, reviewed)) =>
        workbook.set(Some(reviewedWorkbook))
        submissions.update(all => all.filterNot(_.key == fileName) :+ reviewed)
        Some(reviewed)
    }

  /** Grades the answers the scheme names again ([[ReviewedSubmission.toRegrade]]), one after the other once the
    * regrading queued before has ended, and adds the results to the submission's facts; an answer whose grading a
    * saved review holds (`saved`) takes it from there instead ([[ReviewedSubmission.withSavedGradings]]).
    */
  private def queueRegrade(reviewed: ReviewedSubmission, saved: Map[(String, ElementId), InteractionHistoryJson]): Unit = {
    val key = reviewed.key
    val (restored, answers) = reviewed.withSavedGradings(saved.collect { case ((`key`, id), history) => id -> history })
    submissions.update(_.map(current => if current.key == key then restored else current))
    regrading.update(_ ++ answers.map((id, _, _) => key -> id))
    regradeQueue.update(previous => answers.foldLeft(previous.transform(_ => Success(()))) { case (before, (id, regrade, answer)) =>
      before.flatMap(_ => answer.regrade(regrade, fullInfo.workbookContextInformation).map(summary => submissions.update(_.map(current =>
          if current.key == key then current.regraded(id, summary) else current)))
        .recover { case NonFatal(error) => fullInfo.loggerSystemInfo.contentControlLogger.logExceptionWarn(s"Could not grade $id of $key again", error) }
        .map(_ => regrading.update(_ - (key -> id))))
    })
  }
}

object SubmissionReviewState {
  /** The page's own labels (`resources/languageMaps/eva/submissionReview`). */
  object Labels {
    private def id(key: String) = LanguageMapContentId("submissionReview/" + key)

    val Title: LanguageMapContentId = id("title")
    val Introduction: LanguageMapContentId = id("introduction")
    val LoadFiles: LanguageMapContentId = id("loadFiles")
    val DownloadOds: LanguageMapContentId = id("downloadOds")
    val DownloadCsv: LanguageMapContentId = id("downloadCsv")
    val SaveReview: LanguageMapContentId = id("saveReview")
    val Reading: LanguageMapContentId = id("reading")
    val Regrading: LanguageMapContentId = id("regrading")
    val Submission: LanguageMapContentId = id("submission")
    val Criterion: LanguageMapContentId = id("criterion")
    val Previous: LanguageMapContentId = id("previous")
    val Next: LanguageMapContentId = id("next")
    val NextOpen: LanguageMapContentId = id("nextOpen")
    val NoneOpen: LanguageMapContentId = id("noneOpen")
    val Points: LanguageMapContentId = id("points")
    val Automatic: LanguageMapContentId = id("automatic")
    val Met: LanguageMapContentId = id("met")
    val NotMet: LanguageMapContentId = id("notMet")
    val Undecided: LanguageMapContentId = id("undecided")
    val MarkMet: LanguageMapContentId = id("markMet")
    val MarkNotMet: LanguageMapContentId = id("markNotMet")
    val MarkAutomatic: LanguageMapContentId = id("markAutomatic")
    val MarkAutomaticHint: LanguageMapContentId = id("markAutomaticHint")
    val NextOpenAfterMarking: LanguageMapContentId = id("nextOpenAfterMarking")
    val Finished: LanguageMapContentId = id("finished")
    val NotFinished: LanguageMapContentId = id("notFinished")
    val FailedChecks: LanguageMapContentId = id("failedChecks")
    val GradedAgain: LanguageMapContentId = id("gradedAgain")
    val GradingAgain: LanguageMapContentId = id("gradingAgain")
    val UnreadableHistory: LanguageMapContentId = id("unreadableHistory")
    val NotAnswered: LanguageMapContentId = id("notAnswered")
    val Note: LanguageMapContentId = id("note")
    val NoSubmissions: LanguageMapContentId = id("noSubmissions")
    val Problems: LanguageMapContentId = id("problems")
  }
}
