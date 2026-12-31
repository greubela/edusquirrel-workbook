package it.evadid.core.util.io

import java.util.Base64

/** Bytes as Base64 text: the one place the app writes and reads Base64. Reading text that is no Base64 throws. */
object Base64Text {

  def write(bytes: Array[Byte]): String = Base64.getEncoder.encodeToString(bytes)

  def read(text: String): Array[Byte] = Base64.getDecoder.decode(text)

  /** A `data:` URL of `mediaType` holding `bytes`, e.g. an image's source. */
  def dataUrl(mediaType: String, bytes: Array[Byte]): String = s"data:$mediaType;base64,${write(bytes)}"
}
