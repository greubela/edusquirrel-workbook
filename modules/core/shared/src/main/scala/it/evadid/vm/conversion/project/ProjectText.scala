package it.evadid.vm.conversion.project

import java.nio.charset.StandardCharsets.UTF_8
import java.util.Arrays

/** Reject replacement decoding: loading corrupt bytes must never silently change source. */
private[project] object ProjectText {
  def decode(bytes: Array[Byte]): String = {
    val text = new String(bytes, UTF_8)
    if !Arrays.equals(text.getBytes(UTF_8), bytes) then throw ProjectError("Project text is not valid UTF-8.")
    text
  }

  def encode(text: String): Array[Byte] = {
    val bytes = text.getBytes(UTF_8)
    if new String(bytes, UTF_8) != text then throw ProjectError("Project text contains an unpaired Unicode surrogate.")
    bytes
  }
}
