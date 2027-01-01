package it.evadid.homepage.webElements.download

import it.evadid.core.datastructures.language.MessageText
import it.evadid.core.util.browser.DownloadToDisc
import it.evadid.core.util.io.DownloadTo
import it.evadid.core.util.time.InfoUtil
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.turtleStitch.TurtleDrawingScenes
import it.evadid.vm.conversion.layer.Messages
import it.evadid.vm.execution.turtle.EmbroideryFile
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.{TurtleImageFormat, TurtleSceneSvg}
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.TurtleGradingLogic.{CheckedDrawing, TurtleDrawingProblem}

import java.nio.charset.StandardCharsets.UTF_8
import java.time.Instant
import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.util.control.NonFatal

/** Saves what a turtle program draws as a file ([[TurtleImageFormat]]), beside the program's own downloads
  * ([[ProjectDownload]]).
  */
object DrawingDownload {
  /** Writes `drawing` in `format` and saves it, named `title` like every download ([[InfoUtil.downloadName]]) made at
    * `time`; why nothing was saved, if so.
    */
  def download(drawing: CheckedDrawing, format: TurtleImageFormat, title: String, time: Instant,
      downloader: DownloadTo = DownloadToDisc.instance): Future[Option[MessageText]] =
    bytes(drawing, format, title).map(_.fold(Some(_), { file =>
      downloader.downloadFile(s"${InfoUtil.downloadName(title, time)}.${format.fileExtension}", file, format.mediaType)
      None
    })).recover { case NonFatal(error) => Some(MessageText.Untranslated(error.getMessage)) }

  private def bytes(drawing: CheckedDrawing, format: TurtleImageFormat, title: String): Future[Either[MessageText, Array[Byte]]] = {
    lazy val image = TurtleSceneSvg.file(TurtleDrawingScenes.drawingScene(drawing)).left.map(_ => TurtleDrawingProblem.OutsideDisplayRange.text)
    format match {
      case TurtleImageFormat.Svg => Future.successful(image.map(_.svg.getBytes(UTF_8)))
      case TurtleImageFormat.Png => image.fold(reason => Future.successful(Left(reason)),
        file => SvgImage.png(file.svg, file.width, file.height, "white").map(Right(_)))
      case TurtleImageFormat.Dst =>
        Future.successful(EmbroideryFile.dst(drawing.drawn, title).toRight(Messages("TurtleDrawingTooLargeToSew")))
    }
  }
}
