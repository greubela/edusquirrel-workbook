package it.evadid.homepage.webElements.download


import it.evadid.core.datastructures.language.AppLanguage.{EvaLanguage, HumanLanguage, Java, ProgrammingLanguage, Python, SnapLanguage}
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.core.util.InfoUtil
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.layer.{PipelineMessage, PipelineResult}
import it.evadid.vm.conversion.project.{ModuleEncoding, ModuleFormat, ProgrammingProjectFormat, SourceKind}
import it.evadid.workbook.interactions.programming.state.ProgrammingState
import org.scalajs.dom

import java.time.Instant
import scala.scalajs.js
import scala.scalajs.js.typedarray.*

/**
  * Saves programs from the editors in a form the student can open elsewhere, written by the Layer 0 API
  * ([[ProgrammingStateConverter.toBytes]]): a BlueJ project for Java, the program's file for Python and Snap, the shared
  * tree's JSON for Eva. The browser steps are injectable so the flow can be tested without a real download.
  */
object ProjectDownload {
  /** Starts a browser download of `bytes` named `fileName`. */
  trait Saver {
    def save(fileName: String, mimeType: String, bytes: Array[Byte]): Unit
  }

  /** Blob URL plus a temporary `<a download>` link, the standard browser download path. */
  object BrowserSaver extends Saver {
    override def save(fileName: String, mimeType: String, bytes: Array[Byte]): Unit = {
      val blob = new dom.Blob(js.Array(bytes.toTypedArray.buffer), new dom.BlobPropertyBag {
        `type` = mimeType
      })
      val url = dom.URL.createObjectURL(blob)
      val link = dom.document.createElement("a").asInstanceOf[dom.HTMLAnchorElement]
      link.href = url
      link.setAttribute("download", fileName)
      link.style.display = "none"
      dom.document.body.appendChild(link)
      try link.click()
      finally {
        link.remove()
        // Revoke after the click has been handled, so the download can still read the blob.
        js.timers.setTimeout(0)(dom.URL.revokeObjectURL(url))
      }
    }
  }

  /** The project format of a download in `language` named `title`, if `language` has one. */
  def format(language: ProgrammingLanguage, title: String): Option[ProgrammingProjectFormat] = {
    def file(kind: SourceKind) = ProgrammingProjectFormat.SingleFile(ModuleFormat(kind, ModuleEncoding.Source))

    language match {
      case Java => Some(ProgrammingProjectFormat.BlueJ(title))
      case Python => Some(file(SourceKind.PythonModule))
      case SnapLanguage => Some(file(SourceKind.SnapProject))
      case EvaLanguage => Some(file(SourceKind.EvaExpression))
      case _ => None
    }
  }

  def supports(language: ProgrammingLanguage): Boolean = format(language, "").isDefined

  private val mimeTypes = Map("zip" -> "application/zip", Python.fileEnding -> "text/x-python", SnapLanguage.fileEnding -> "application/xml",
    EvaLanguage.fileEnding -> "application/json")

  /** Writes `state` in the format of `language` and saves it as `title` with the format's extension, an archive's
    * entries modified `now`. Right is the saved file's name; Left why nothing was saved: the failed step's message
    * (a [[it.evadid.vm.conversion.project.ProjectError]] fails the packing step).
    */
  def download(state: ProgrammingState, language: ProgrammingLanguage, title: String,
      saver: Saver = BrowserSaver, now: () => Instant = () => Instant.now()): Either[LanguageMap[HumanLanguage], String] =
    format(language, title).toRight(PipelineMessage(s"Downloading ${language.name} projects is not supported.",
        s"${language.name}-Projekte können nicht heruntergeladen werden."))
      .flatMap { format =>
        ProgrammingStateConverter.toBytes(state, format, modified = now()) match {
          case PipelineResult.Succeeded(bytes, _) =>
            val fileName = s"${InfoUtil.fileNameSafe(title)}.${format.fileExtension}"
            saver.save(fileName, mimeTypes.getOrElse(format.fileExtension, "text/plain"), bytes)
            Right(fileName)
          case failed: PipelineResult.Failed => Left(failed.error.message)
        }
      }
}
