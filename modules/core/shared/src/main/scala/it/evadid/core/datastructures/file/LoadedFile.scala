package it.evadid.core.datastructures.file

import it.evadid.core.util.io.Base64Text
import upickle.default.*

trait LoadedFile {

  def description: FileDescription

  def data: Array[Byte]

  override def toString: String = "LoadedFile(" + description.toString + ": " + data.length + " bytes)"

  lazy val fileDataAsUtf8String: String = new String(data, "UTF-8")

}

object LoadedFile {

  private case class BasicLoadedFile(description: FileDescription, data: Array[Byte]) extends LoadedFile {

  }

  /** Wire form: file name (never the source location, which may be a path or a `data:` URL), declared media type,
    * copyright and Base64-encoded bytes. */
  private case class LoadedFileJson(filename: String, mediaType: Option[String], copyrightInfo: CopyrightInfo, base64Data: String) derives ReadWriter

  given ReadWriter[LoadedFile] = readwriter[LoadedFileJson].bimap[LoadedFile](
    file => LoadedFileJson(file.description.filenameWithExtension, file.description.mediaType, file.description.copyrightInfo,
      Base64Text.write(file.data)),
    json => NamedDataFileDescription(json.filename, Base64Text.read(json.base64Data), json.copyrightInfo, json.mediaType)
  )

  def apply(description: FileDescription, data: Array[Byte]): LoadedFile = BasicLoadedFile(description, data)


}
