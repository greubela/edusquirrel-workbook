package it.evadid.core.util.io.zip

import java.util.zip.Inflater
import scala.concurrent.{ExecutionContext, Future, blocking}

/** Raw DEFLATE, with a hard output bound before allocation, using the JVM's standard inflater. */
private[zip] object ZipInflater {
  def inflate(bytes: Array[Byte], expectedSize: Int)(using ExecutionContext): Future[Array[Byte]] = Future(blocking {
    require(expectedSize >= 0)
    val inflater = new Inflater(true)
    try {
      inflater.setInput(bytes)
      val output = new Array[Byte](expectedSize + 1)

      @annotation.tailrec
      def read(offset: Int): Int = {
        val count = inflater.inflate(output, offset, output.length - offset)
        val length = offset + count
        if length > expectedSize then throw ZipArchiveError("ZIP entry expands beyond its declared size.")
        if inflater.finished() then length
        else if count == 0 then throw ZipArchiveError("Truncated or unsupported DEFLATE stream.")
        else read(length)
      }

      val size = read(0)
      if inflater.getRemaining != 0 then throw ZipArchiveError("Trailing data after DEFLATE stream.")
      output.take(size)
    } finally inflater.end()
  })
}
