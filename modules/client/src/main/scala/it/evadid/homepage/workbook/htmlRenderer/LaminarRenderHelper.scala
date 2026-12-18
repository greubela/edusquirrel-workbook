package it.evadid.homepage.workbook.htmlRenderer

import com.raquo.laminar.api.L
import com.raquo.laminar.api.L.*
import com.raquo.laminar.nodes.ReactiveHtmlElement
import it.evadid.core.datastructures.file.{CopyrightInfo, LoadedFile}
import it.evadid.homepage.control.model.FullInfo
import it.evadid.core.util.logging.Logger
import org.scalajs.dom
import org.scalajs.dom.html.Input
import org.scalajs.dom.{HTMLInputElement, MouseEvent, html}

import scala.concurrent.{ExecutionContext, Future}

/** Language-map text, tooltips and small DOM helpers for one page state. */
final case class LaminarRenderHelper(fullInfo: FullInfo) {

  /* Logging */
  val uiAndDomLogger: Logger = fullInfo.loggerSystemInfo.uiAndDomLogger

  /* Custom Elements */
  def createTooltip(text: String): Seq[Modifier[ReactiveHtmlElement[html.Element]]] = {
    Seq(
      cls := "custom-tooltip-target",
      dataAttr("tooltip") := text
    )
  }

  def createTooltip(text: Signal[String]): Seq[Modifier[ReactiveHtmlElement[html.Element]]] = {
    Seq(
      cls := "custom-tooltip-target",
      dataAttr("tooltip") <-- text
    )
  }

  def onClickedOutside(onClickedOutside: MouseEvent => Unit): Modifier[HtmlElement] = {
    onClick --> { (event: MouseEvent) =>
      val dialog = event.currentTarget.asInstanceOf[dom.html.Element]
      val rect = dialog.getBoundingClientRect()
      val clickedOutside = event.clientX < rect.left || event.clientX > rect.right || event.clientY < rect.top || event.clientY > rect.bottom
      if (clickedOutside) onClickedOutside(event)
    }
  }

  /* Create Fileupload Helper */

  def sessionFileUploadInput(logger: Logger, onNewUploadFileSelected: LoadedFile => Any): ReactiveHtmlElement[HTMLInputElement] =
    fileUploadInput(logger, ".eva,application/json", multiple = false, _.foreach(onNewUploadFileSelected))

  /** A hidden file input: `onSelected` receives the chosen files, read in their order. */
  def fileUploadInput(logger: Logger, accepted: String, multiple: Boolean, onSelected: Seq[LoadedFile] => Any): ReactiveHtmlElement[HTMLInputElement] =
    input(
      hidden := true,
      typ := "file",
      accept := accepted,
      L.multiple := multiple,
      onChange --> { event =>
        val inputElement = event.target.asInstanceOf[Input]
        val files = (0 until inputElement.files.length).map(inputElement.files.item(_))
        if files.isEmpty then logger.logInfo("Closed File Upload Button without selecting a file!")
        else {
          given ExecutionContext = ExecutionContext.global

          Future.sequence(files.map(file =>
            fullInfo.contentControl.fileFactory.fromFile(file, CopyrightInfo.unknownCopyrightInfo).loadData())).foreach(onSelected)
        }
        // Choosing the same files again reads them again.
        inputElement.value = ""
      }
    )

}
