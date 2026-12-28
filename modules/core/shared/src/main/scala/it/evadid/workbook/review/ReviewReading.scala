package it.evadid.workbook.review

import it.evadid.workbook.abstractions.{ElementId, WorkbookId}

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.util.io.zip.ZipArchive
import it.evadid.workbook.content.{DigitalWorkbookCatalog, WorkbookFactory}
import it.evadid.workbook.session.SessionData

import java.nio.charset.StandardCharsets.UTF_8
import scala.util.{Failure, Success}

/** The workbook under review and its grading scheme. */
final case class ReviewedWorkbook(workbookId: ElementId, scheme: ReviewScheme)

/** A file that could not be reviewed: why (a label) and what it found. */
final case class ReviewProblem(fileName: String, reason: LanguageMapContentId, detail: String)

object ReviewProblem {
  private def id(key: String) = LanguageMapContentId("submissionReview/" + key)

  val Unreadable: LanguageMapContentId = id("problemUnreadable")
  val NoScheme: LanguageMapContentId = id("problemNoScheme")
  val OtherWorkbook: LanguageMapContentId = id("problemOtherWorkbook")

  def unreadable(fileName: String, error: Throwable): ReviewProblem =
    ReviewProblem(fileName, Unreadable, Option(error.getMessage).getOrElse(error.toString))
}

/** How the review reads submitted session files. */
object ReviewReading {
  /** Archives of session files are larger than projects: each file up to 256 MiB, 1 GiB in all. */
  val ArchiveLimits: ZipArchive.Limits = ZipArchive.Limits(256 * 1024 * 1024, 1024 * 1024 * 1024, 4096)

  /** Whether an archive entry holds a submission: a session file or a nested archive of them (the submission archive
    * mails attach each session as `.eva.zip`).
    */
  def holdsSubmissions(path: String): Boolean = path.toLowerCase.endsWith(".eva") || isArchive(path)

  def isArchive(fileName: String): Boolean = fileName.toLowerCase.endsWith(".zip")

  /** The submission the session file `bytes` holds, reviewed against the current definition of its workbook and that
    * workbook's scheme; a problem if it is unreadable, its workbook has no scheme, or it is not of `reviewing`, the
    * workbook already under review.
    */
  def read(fileName: String, bytes: Array[Byte], reviewing: Option[ReviewedWorkbook],
      catalog: WorkbookId => Option[WorkbookFactory] = DigitalWorkbookCatalog.factory): Either[ReviewProblem, (ReviewedWorkbook, ReviewedSubmission)] =
    SessionData.readFile(new String(bytes, UTF_8), catalog(_).map(_.createEverything)) match {
      case Failure(error) => Left(ReviewProblem.unreadable(fileName, error))
      case Success(session) =>
        val workbookId = session.workbookInfo.loadedWorkbook.workbookId
        val factory = catalog(workbookId)
        (factory, factory.flatMap(_.reviewScheme), reviewing) match {
          case (_, _, Some(reviewed)) if reviewed.workbookId != workbookId => Left(ReviewProblem(fileName, ReviewProblem.OtherWorkbook, workbookId.text))
          case (Some(factory), Some(scheme), _) =>
            val current = session.copy(workbookInfo = session.workbookToContinue(Some(factory.createEverything)))
            Right(ReviewedWorkbook(workbookId, scheme) -> ReviewedSubmission(ReviewFacts(Submission(fileName, current), Map.empty), scheme))
          case _ => Left(ReviewProblem(fileName, ReviewProblem.NoScheme, workbookId.text))
        }
    }
}
