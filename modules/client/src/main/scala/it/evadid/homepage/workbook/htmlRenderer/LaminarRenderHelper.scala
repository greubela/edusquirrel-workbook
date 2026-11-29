package it.evadid.homepage.workbook.htmlRenderer

import com.raquo.laminar.api.L.*
import com.raquo.laminar.nodes.ReactiveHtmlElement
import it.evadid.core.datastructures.file.{CopyrightInfo, LoadedFile}
import it.evadid.homepage.control.model.FullInfo
import it.evadid.util.logging.Logger
import org.scalajs.dom
import org.scalajs.dom.{File, HTMLInputElement, MouseEvent, html}

import scala.concurrent.ExecutionContext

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

  def sessionFileUploadInput(logger: Logger, onNewUploadFileSelected: LoadedFile => Any): ReactiveHtmlElement[HTMLInputElement] = {
    input(
      hidden := true,
      typ := "file",
      accept := ".eva,application/json",
      onChange --> { event =>
        val inputElement = event.target.asInstanceOf[org.scalajs.dom.html.Input]
        if (inputElement.files.length > 0) {
          val file: File = inputElement.files.item(0)
          val fd = fullInfo.contentControl.fileFactory.fromFile(file, CopyrightInfo.unknownCopyrightInfo)
          fd.loadData().foreach(onNewUploadFileSelected)(using ExecutionContext.global)
        } else {
          logger.logInfo("Closed File Upload Button without selecting a file!")
        }
      }
    )
  }

}
