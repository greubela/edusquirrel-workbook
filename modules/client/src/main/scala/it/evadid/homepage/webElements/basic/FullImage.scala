package it.evadid.homepage.webElements.basic

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.canvas.AppImage
import it.evadid.core.datastructures.file.*
import it.evadid.core.util.browser.JsHelpers

sealed trait FullImage extends AppImage {
  def newDomImage: HtmlElement
}


object FullImage {

  case class LoadedFileImage(loadedFile: LoadedFile) extends FullImage {

    override lazy val imageSourceString: String = {
      val b64str = JsHelpers.byteArrayToBase64String(loadedFile.data)
      // Browsers only render SVG data URLs with the registered media type image/svg+xml.
      val subtype = loadedFile.description.structure.extensionOrEmpty.toLowerCase match {
        case "svg" => "svg+xml"
        case "jpg" => "jpeg"
        case other => other
      }
      "data:image/" + subtype + ";base64, " + b64str
    }

    override def newDomImage: HtmlElement = img(
      src := imageSourceString
    )
  }

  def apply(loadedFile: LoadedFile): FullImage = LoadedFileImage(loadedFile)

}
