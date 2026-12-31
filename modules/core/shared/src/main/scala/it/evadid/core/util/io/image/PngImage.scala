package it.evadid.core.util.io.image

import it.evadid.core.util.io.zip.{ZipArchive, ZipInflater}

import java.nio.charset.StandardCharsets.US_ASCII
import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.NonFatal

/** A decoded PNG image: its size and its colours row by row, each as `0xRRGGBB` (transparency is dropped). */
final case class PngImage(width: Int, height: Int, colors: Vector[Int])

/** PNG files without dependencies, so the browser and the JVM decode alike: 8 bits per channel, grey, grey with alpha,
  * palette, RGB or RGBA, not interlaced. Other PNGs are refused with a reason rather than read half. User: the network
  * trainer's data sets ([[it.evadid.workbook.interactions.network.NetworkImages.load]]).
  */
object PngImage {
  private val signature: Seq[Int] = Seq(137, 80, 78, 71, 13, 10, 26, 10)

  private final case class Chunk(kind: String, data: Array[Byte])

  private final case class Header(width: Int, height: Int, channels: Int, palette: Boolean)

  /** The image `bytes` hold, or why they hold none this decoder reads; at most `maxPixels` pixels. */
  def decode(bytes: Array[Byte], maxPixels: Int)(using ExecutionContext): Future[Either[String, PngImage]] = {
    val parts = for {
      chunks <- chunks(bytes)
      header <- chunks.find(_.kind == "IHDR").toRight("The PNG has no header").flatMap(chunk => header(chunk.data))
      _ <- Either.cond(header.width.toLong * header.height <= maxPixels, (), s"The image has more than $maxPixels pixels")
      palette = chunks.find(_.kind == "PLTE").map(_.data.grouped(3).collect { case Array(r, g, b) => rgb(r & 255, g & 255, b & 255) }.toVector)
      _ <- Either.cond(!header.palette || palette.nonEmpty, (), "The PNG has no palette")
      zlib = Array.concat(chunks.filter(_.kind == "IDAT").map(_.data) *)
      _ <- Either.cond(zlib.length > 6 && (zlib(0) & 0x0F) == 8, (), "The PNG's image data is no zlib stream")
    } yield (header, palette.getOrElse(Vector.empty), zlib.slice(2, zlib.length - 4))
    parts match {
      case Left(reason) => Future.successful(Left(reason))
      case Right((header, palette, deflated)) =>
        val rowBytes = header.width * header.channels
        ZipInflater.inflate(deflated, header.height * (rowBytes + 1)).map { data =>
          if data.length != header.height * (rowBytes + 1) then Left("The PNG's image data has the wrong size")
          else unfiltered(data, header.height, rowBytes, header.channels).map { rows =>
            PngImage(header.width, header.height, rows.flatMap(_.grouped(header.channels).map(color(_, header, palette))))
          }
        }.recover { case NonFatal(error) => Left(s"The PNG's image data cannot be decompressed: ${error.getMessage}") }
    }
  }

  private def rgb(r: Int, g: Int, b: Int): Int = (r << 16) | (g << 8) | b

  private def color(channels: Vector[Int], header: Header, palette: Vector[Int]): Int =
    if header.palette then palette.lift(channels(0)).getOrElse(0)
    else if header.channels <= 2 then rgb(channels(0), channels(0), channels(0))
    else rgb(channels(0), channels(1), channels(2))

  private def u32(bytes: Array[Byte], at: Int): Long =
    (0 until 4).foldLeft(0L)((value, i) => (value << 8) | (bytes(at + i) & 255))

  /** The chunks in their order up to the end chunk, each checked against its checksum. */
  private def chunks(bytes: Array[Byte]): Either[String, Vector[Chunk]] = {
    @annotation.tailrec
    def from(at: Int, found: Vector[Chunk]): Either[String, Vector[Chunk]] =
      if at + 12 > bytes.length then Left("The PNG ends before its end chunk")
      else {
        val length = u32(bytes, at)
        if length > bytes.length - at - 12 then Left("The PNG ends inside a chunk")
        else {
          val typed = bytes.slice(at + 4, at + 8 + length.toInt)
          val chunk = Chunk(new String(typed.take(4), US_ASCII), typed.drop(4))
          if ZipArchive.crc32(typed) != u32(bytes, at + 8 + length.toInt).toInt then Left(s"The PNG's ${chunk.kind} chunk is damaged")
          else if chunk.kind == "IEND" then Right(found)
          else from(at + 12 + length.toInt, found :+ chunk)
        }
      }

    if bytes.length < 8 || bytes.take(8).map(_ & 255).toSeq != signature then Left("The file is no PNG") else from(8, Vector.empty)
  }

  private def header(data: Array[Byte]): Either[String, Header] =
    if data.length != 13 then Left("The PNG's header is damaged")
    else {
      val (width, height) = (u32(data, 0), u32(data, 4))
      val (depth, kind, interlace) = (data(8) & 255, data(9) & 255, data(12) & 255)
      val channels = Map(0 -> 1, 2 -> 3, 3 -> 1, 4 -> 2, 6 -> 4).get(kind)
      if width == 0 || height == 0 || width > Int.MaxValue / 4 || height > Int.MaxValue / 4 then Left("The PNG's size is invalid")
      else if depth != 8 || interlace != 0 || channels.isEmpty then Left("Only PNGs with 8 bits per channel that are not interlaced are read")
      else Right(Header(width.toInt, height.toInt, channels.getOrElse(1), kind == 3))
    }

  /** The rows' bytes with each row's filter undone (PNG's filter types 0 to 4). */
  private def unfiltered(data: Array[Byte], height: Int, rowBytes: Int, step: Int): Either[String, Vector[Vector[Int]]] =
    (0 until height).foldLeft[Either[String, Vector[Vector[Int]]]](Right(Vector.empty)) { (done, y) =>
      done.flatMap { rows =>
        val prior = rows.lastOption.getOrElse(Vector.fill(rowBytes)(0))
        val start = y * (rowBytes + 1)
        val filter = data(start) & 255
        Option.when(filter <= 4)((0 until rowBytes).foldLeft(Vector.empty[Int]) { (row, x) =>
          val (a, b, c) = (if x >= step then row(x - step) else 0, prior(x), if x >= step then prior(x - step) else 0)
          val predicted = filter match {
            case 0 => 0
            case 1 => a
            case 2 => b
            case 3 => (a + b) / 2
            case _ =>
              val p = a + b - c
              if (p - a).abs <= (p - b).abs && (p - a).abs <= (p - c).abs then a else if (p - b).abs <= (p - c).abs then b else c
          }
          row :+ (((data(start + 1 + x) & 255) + predicted) & 255)
        }).toRight(s"The PNG uses the unknown filter $filter").map(rows :+ _)
      }
    }
}
