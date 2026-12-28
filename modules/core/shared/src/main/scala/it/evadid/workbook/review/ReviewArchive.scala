package it.evadid.workbook.review

import it.evadid.core.util.io.JsonText
import it.evadid.core.util.io.zip.ZipArchive
import it.evadid.workbook.abstractions.ElementId
import it.evadid.workbook.sync.model.InteractionHistoryJson
import upickle.default.*

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant
import scala.concurrent.{ExecutionContext, Future}
import scala.util.Success

/** A review in progress, saved to continue it later: a ZIP of the files it read, as they were loaded (an archive of
  * submissions stays one file), and [[ReviewFile]] with the reviewer's decisions and the answers graded again, each as a
  * history of its gradings ([[InteractionReview.regradedHistory]]). Reading the files again gives the same submissions,
  * whose saved gradings then need not run again.
  */
final case class ReviewArchive(files: Seq[(String, Array[Byte])], decisions: ReviewDecisions,
    regraded: Map[(String, ElementId), InteractionHistoryJson]) {
  /** The archive, written at `time`. */
  def write(time: Instant): Array[Byte] = {
    import ReviewArchive.*
    val paths = files.zipWithIndex.map { case ((name, _), index) => s"files/${index + 1}-${name.replaceAll("[^A-Za-z0-9._ -]", "_")}" }
    val saved = Saved(files.map(_._1).zip(paths).map(SavedFile.apply),
      decisions.marks.toSeq.sortBy(_._1).map { case ((submission, criterion), met) => SavedMark(submission, criterion, met) },
      decisions.notes.toSeq.sorted.map(SavedNote.apply),
      regraded.toSeq.sortBy(_._1).map { case ((submission, interaction), history) => SavedRegrading(submission, interaction, history) })
    // The paths are numbered and reduced to safe characters, so the archive is always written.
    ZipArchive.write((ReviewFile -> JsonText.render(writeJs(saved), indent = 2).getBytes(UTF_8)) +: paths.zip(files.map(_._2)), time)
      .fold(throw _, identity)
  }
}

object ReviewArchive {
  /** The review's own file in the archive; an archive holding it is a saved review. */
  val ReviewFile = "review.json"

  private final case class SavedFile(name: String, path: String) derives ReadWriter

  private final case class SavedMark(submission: String, criterion: String, met: Boolean) derives ReadWriter

  private final case class SavedNote(submission: String, note: String) derives ReadWriter

  private final case class SavedRegrading(submission: String, interaction: ElementId, history: InteractionHistoryJson) derives ReadWriter

  private final case class Saved(files: Seq[SavedFile], marks: Seq[SavedMark], notes: Seq[SavedNote],
      regraded: Seq[SavedRegrading]) derives ReadWriter

  /** The saved review the ZIP `bytes` holds; `None` for another file. */
  def read(bytes: Array[Byte], limits: ZipArchive.Limits)(using ExecutionContext): Future[Option[ReviewArchive]] =
    Future.fromTry(ZipArchive.entries(bytes, limits).toTry).transformWith {
      case Success(entries) if entries.exists(_.path == ReviewFile) =>
        ZipArchive.files(bytes, limits).map { contents =>
          val byPath = contents.toMap
          val saved = JsonText.read[Saved](new String(byPath(ReviewFile), UTF_8))
          Some(ReviewArchive(
            saved.files.map(file => file.name -> byPath.getOrElse(file.path, throw IllegalArgumentException(s"The saved review lacks ${file.path}"))),
            ReviewDecisions(saved.marks.map(mark => (mark.submission, mark.criterion) -> mark.met).toMap,
              saved.notes.map(note => note.submission -> note.note).toMap),
            saved.regraded.map(regrading => (regrading.submission, regrading.interaction) -> regrading.history).toMap))
        }
      case _ => Future.successful(None)
    }
}
