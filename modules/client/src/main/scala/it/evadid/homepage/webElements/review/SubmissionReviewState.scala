package it.evadid.homepage.webElements.review

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.file.LoadedFile
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.time.InfoUtil
import it.evadid.core.util.io.zip.ZipArchive
import it.evadid.homepage.control.model.FullInfo
import it.evadid.workbook.content.DigitalWorkbookCatalog
import it.evadid.workbook.review.*
import it.evadid.workbook.session.SessionData
import it.evadid.workbook.sync.model.InteractionHistoryJson

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.NonFatal
import scala.util.{Failure, Success, Try}

/** The workbook under review and its grading scheme. */
final case class ReviewedWorkbook(workbookId: String, scheme: ReviewScheme)

/** A file that could not be reviewed: why (a label) and what it found. */
final case class ReviewProblem(fileName: String, reason: LanguageMapContentId, detail: String)

/** Where the reviewer is: the submission and the criterion, by index. */
final case class ReviewPosition(submission: Int, criterion: Int)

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
  val regrading: Var[Set[(String, String)]] = Var(Set.empty)
  /** The end of the regrading queued so far; regrading a further submission starts after it. */
  private val regradeQueue: Var[Future[Unit]] = Var(Future.unit)

  val criteria: Signal[Vector[ReviewCriterion]] = workbook.signal.map(_.fold(Vector.empty)(_.scheme.criteria.toVector))

  /** The positions no scheme and no reviewer decided, submission by submission. */
  val open: Signal[Vector[ReviewPosition]] = Signal.combine(submissions.signal, decisions.signal).map(openPositions)
  /** Whether marking a criterion met or not moves on to the next open position. */
  val toNextOpenAfterMarking: Var[Boolean] = Var(false)

  // ---- navigation

  def moveSubmission(by: Int): Unit = position.update(current => current.copy(submission = wrap(current.submission + by, submissions.now().size)))

  def moveCriterion(by: Int): Unit = position.update(current =>
    current.copy(criterion = wrap(current.criterion + by, workbook.now().fold(0)(_.scheme.criteria.size))))

  def select(to: ReviewPosition): Unit = position.set(to)

  /** The next open position after the current one, submission by submission, starting over at the first. */
  def toNextOpen(openPositions: Vector[ReviewPosition]): Unit = {
    val current = position.now()

    def order(at: ReviewPosition) = (at.submission, at.criterion)

    openPositions.find(at => Ordering[(Int, Int)].gt(order(at), order(current))).orElse(openPositions.headOption).foreach(position.set)
  }

  // ---- decisions

  /** Marks `criterion` of `submission` met or not, or leaves it to the scheme again (`None`); a mark moves on to the
    * next open position if the reviewer chose so ([[toNextOpenAfterMarking]]).
    */
  def mark(submission: String, criterion: String, met: Option[Boolean]): Unit = {
    decisions.update(_.marked(submission, criterion, met))
    if met.isDefined && toNextOpenAfterMarking.now() then toNextOpen(openPositions(submissions.now(), decisions.now()))
  }

  def note(submission: String, text: String): Unit = decisions.update(_.noted(submission, text))

  // ---- downloads

  /** The review as a spreadsheet: `ods`, else CSV; labels in the current language. */
  def download(ods: Boolean): Unit = workbook.now().foreach { reviewed =>
    val rows = ReviewSheet.rows(reviewed.scheme, submissions.now(), decisions.now(), fullInfo.signals.texts.now().text)
    val name = InfoUtil.downloadName("review " + reviewed.workbookId)
    if ods then fullInfo.contentControl.downloadToDisc.downloadFile(name + ".ods", ReviewSheet.ods(rows, Instant.now()))
    else fullInfo.contentControl.downloadToDisc.downloadFile(name + ".csv", ReviewSheet.csv(rows))
  }

  /** The review so far as a [[ReviewArchive]], to continue it later by loading it again. */
  def save(): Unit = workbook.now().foreach { reviewed =>
    val regraded = submissions.now().flatMap(current => current.facts.regraded.flatMap((id, summary) =>
      current.submission.interaction(id).map(answer => (current.key, id) -> answer.regradedHistory(summary)))).toMap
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
  private def loadFile(fileName: String, bytes: Array[Byte], saved: Map[(String, String), InteractionHistoryJson]): Future[Unit] =
    ReviewArchive.read(bytes, ArchiveLimits).flatMap {
      case Some(review) => sequentially(review.files)((name, content) => loadFile(name, content, review.regraded))
        .map(_ => decisions.update(current => ReviewDecisions(current.marks ++ review.decisions.marks, current.notes ++ review.decisions.notes)))
      case None => loadBytes(fileName, bytes, saved).map(read => if read > 0 then files.update(_ :+ (fileName -> bytes)))
    }.recover(failed(fileName, ()))

  /** Reads the submissions `bytes` holds and returns how many. */
  private def loadBytes(fileName: String, bytes: Array[Byte], saved: Map[(String, String), InteractionHistoryJson]): Future[Int] = {
    val name = fileName.toLowerCase
    val loaded =
      if name.endsWith(".zip") then Future(ZipArchive.entries(bytes, ArchiveLimits)).flatMap(entries =>
        entries.filter(entry => entry.path.toLowerCase.endsWith(".eva") || entry.path.toLowerCase.endsWith(".zip"))
          .foldLeft(Future.successful(0))((before, entry) => before.flatMap(count =>
            ZipArchive.content(entry).flatMap(loadBytes(entry.path, _, saved)).recover(failed(entry.path, 0)).map(_ + count))))
      else Future(read(fileName, bytes).map(queueRegrade(_, saved)).size)
    loaded.recover(failed(fileName, 0))
  }

  private def failed[A](fileName: String, instead: A): PartialFunction[Throwable, A] = {
    case NonFatal(error) =>
      problems.update(_ :+ ReviewProblem(fileName, Labels.ProblemUnreadable, Option(error.getMessage).getOrElse(error.toString)))
      instead
  }

  /** The submission `bytes` holds, added under `fileName` (replacing one read before); `None` if it is not reviewed. */
  private def read(fileName: String, bytes: Array[Byte]): Option[ReviewedSubmission] = {
    def problem(reason: LanguageMapContentId, detail: String): Option[ReviewedSubmission] = {
      problems.update(_ :+ ReviewProblem(fileName, reason, detail))
      None
    }

    SessionData.readFile(new String(bytes, UTF_8), DigitalWorkbookCatalog.factory(_).map(_.createEverything)) match {
      case Failure(error) => problem(Labels.ProblemUnreadable, Option(error.getMessage).getOrElse(error.toString))
      case Success(session) =>
        val workbookId = session.workbookInfo.loadedWorkbook.workbookId
        val factory = DigitalWorkbookCatalog.factory(workbookId)
        (factory, factory.flatMap(_.reviewScheme), workbook.now()) match {
          case (_, _, Some(reviewed)) if reviewed.workbookId != workbookId => problem(Labels.ProblemOtherWorkbook, workbookId)
          case (Some(factory), Some(scheme), _) =>
            workbook.set(Some(ReviewedWorkbook(workbookId, scheme)))
            val current = session.copy(workbookInfo = session.workbookToContinue(Some(factory.createEverything)))
            val reviewed = ReviewedSubmission(ReviewFacts(Submission(fileName, current), Map.empty), scheme)
            submissions.update(all => all.filterNot(_.key == fileName) :+ reviewed)
            Some(reviewed)
          case _ => problem(Labels.ProblemNoScheme, workbookId)
        }
    }
  }

  /** Grades the answers the scheme names again ([[InteractionReview.regradable]]), one after the other once the
    * regrading queued before has ended, and adds the results to the submission's facts; an answer whose grading a
    * saved review holds (`saved`) takes it from there instead. An answer that cannot be graded again keeps its criteria
    * open.
    */
  private def queueRegrade(reviewed: ReviewedSubmission, saved: Map[(String, String), InteractionHistoryJson]): Unit = {
    val key = reviewed.key
    val all = reviewed.scheme.regrade.toSeq.sortBy(_._1).flatMap((id, regrade) => reviewed.submission.interaction(id).filter(_.regradable(regrade)).map((id, regrade, _)))
    val restored = all.flatMap((id, regrade, answer) => saved.get(key -> id).flatMap(history => Try(answer.regraded(regrade, history)).toOption).map(id -> _))
    submissions.update(_.map(current => if current.key == key then restored.foldLeft(current) { case (before, (id, summary)) => before.regraded(id, summary) } else current))
    val answers = all.filterNot((id, _, _) => restored.exists(_._1 == id))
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
  /** Archives of session files are larger than projects: each file up to 256 MiB, 1 GiB in all. */
  val ArchiveLimits: ZipArchive.Limits = ZipArchive.Limits(256 * 1024 * 1024, 1024 * 1024 * 1024, 4096)

  private def openPositions(all: Vector[ReviewedSubmission], decided: ReviewDecisions): Vector[ReviewPosition] =
    all.zipWithIndex.flatMap((reviewed, submission) => reviewed.scheme.criteria.zipWithIndex.collect {
      case (criterion, index) if reviewed.met(criterion, decided).isEmpty => ReviewPosition(submission, index)
    })

  private def wrap(index: Int, size: Int): Int = if size == 0 then 0 else ((index % size) + size) % size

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
    val ProblemUnreadable: LanguageMapContentId = id("problemUnreadable")
    val ProblemNoScheme: LanguageMapContentId = id("problemNoScheme")
    val ProblemOtherWorkbook: LanguageMapContentId = id("problemOtherWorkbook")
  }
}
