package it.evadid.core.util.io.binary

/** Big-endian byte fields for binary formats (evacuationGrid's scenario strings, evacuationFlow's Base64 graphs). Reading
  * malformed bytes throws, as the formats' converters do.
  */
object ByteFields {

  /** A byte read as 0 to 255. */
  def unsigned(byte: Byte): Int = byte & 0xff

  def writeInt(value: Int): Array[Byte] = Array((value >> 24).toByte, (value >> 16).toByte, (value >> 8).toByte, value.toByte)

  def readInt(bytes: Array[Byte]): Int = {
    require(bytes.length == 4, s"An int has 4 bytes, not ${bytes.length}")
    bytes.foldLeft(0)((value, byte) => (value << 8) | unsigned(byte))
  }

  def writeShort(value: Short): Array[Byte] = Array((value >> 8).toByte, value.toByte)

  def readShort(bytes: Array[Byte]): Short = {
    require(bytes.length == 2, s"A short has 2 bytes, not ${bytes.length}")
    ((unsigned(bytes(0)) << 8) | unsigned(bytes(1))).toShort
  }

  /** The formats' flag byte, which writes true as 0 and false as 1. */
  def writeBoolean(value: Boolean): Array[Byte] = Array((if (value) 0 else 1).toByte)

  def readBoolean(bytes: Array[Byte]): Boolean = {
    require(bytes.length == 1 && (bytes(0) == 0 || bytes(0) == 1), "A flag is one byte, 0 or 1")
    bytes(0) == 0
  }

  /** An index in as few bytes as it needs, 1 to 4 (negative numbers need 4). */
  def writeIndex(value: Int): Array[Byte] = writeInt(value).dropWhile(_ == 0).padTo(1, 0.toByte)

  /** An index of 1 to 4 bytes, the missing leading bytes being 0. */
  def readIndex(bytes: Array[Byte]): Int = {
    require(bytes.nonEmpty && bytes.length <= 4, s"An index has 1 to 4 bytes, not ${bytes.length}")
    readInt(bytes.reverse.padTo(4, 0.toByte).reverse)
  }

  /** Indices of equal width: their count (4 bytes), the width (1 byte), then each index padded to it. */
  def writeIndices(values: Seq[Int]): Array[Byte] = {
    val fields = values.map(writeIndex)
    val width = fields.map(_.length).maxOption.getOrElse(0)
    writeInt(values.length) ++ Array(width.toByte) ++ fields.flatMap(field => Array.fill(width - field.length)(0.toByte) ++ field)
  }

  def readIndices(bytes: Array[Byte]): Seq[Int] = {
    require(bytes.length >= 5, "Indices start with their count and width")
    val count = readInt(bytes.take(4))
    val width = unsigned(bytes(4))
    require(count >= 0 && (count == 0 || width > 0) && bytes.length.toLong - 5 == count.toLong * width,
      "The indices do not fill the bytes after their count and width")
    if (count == 0) Nil else bytes.drop(5).grouped(width).map(readIndex).toList
  }
}
