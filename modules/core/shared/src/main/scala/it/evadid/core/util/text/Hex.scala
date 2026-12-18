package it.evadid.core.util.text

/** Bytes as lowercase hexadecimal text, two digits per byte. */
object Hex {
  private val digits = "0123456789abcdef"

  def lower(bytes: Array[Byte]): String =
    bytes.iterator.map(byte => s"${digits((byte & 255) >>> 4)}${digits(byte & 15)}").mkString
}
