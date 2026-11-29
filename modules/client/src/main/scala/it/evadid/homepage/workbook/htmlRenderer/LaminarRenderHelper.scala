package it.evadid.homepage.workbook.htmlRenderer

import com.raquo.laminar.api.L.*
import com.raquo.laminar.nodes.ReactiveHtmlElement
import it.evadid.core.datastructures.file.{CopyrightInfo, LoadedFile}
import it.evadid.core.datastructures.language.{LanguageMap, LanguageMapContent, LanguageMapContentId}
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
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

  /* Signal Fetching */

  def workbookContentSignal(content: it.evadid.core.datastructures.language.WorkbookContent): Signal[String] = {
    import it.evadid.core.datastructures.language.WorkbookContent.*
    content match {
      case LanguageMapBasedContent(map) => textSignal(map)
      case IdBasedContent(id) => textSignal(id)
      case HardcodedContent(text) => Val(text)
    }
  }

  def textSignal(content: LanguageMap[HumanLanguage]): Signal[String] = fullInfo.signals.stringFromLanguageMap(content)

  def textSignal(contentIdAsString: String): Signal[String] = textSignal(LanguageMapContentId(contentIdAsString))

  /** The text of `contentId` for the current languages. */
  def textSignal(contentId: LanguageMapContentId): Signal[String] = templateSignal(contentId, Nil)

  /** The text of `contentId` with a template's underscores filled in with `values` in order. */
  def templateSignal(contentId: LanguageMapContentId, values: Seq[String]): Signal[String] =
    fullInfo.signals.contentSignal(contentId).map {
      case Some(text: LanguageMapContent.Text) => text.filledIn(values)
      case Some(other) => other.asString
      case None => s"[${contentId.fullId}]"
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
