package it.evadid.core.util.io.zip

import java.nio.charset.StandardCharsets.UTF_8
import scala.concurrent.{ExecutionContext, Future}

/** Gzip-compressed tar archives (`.tar.gz`, `.tgz`), read like [[ZipArchive]] within the same [[ZipArchive.Limits]] and
  * with the same path rules: one gzip member is inflated by the platform's raw DEFLATE and checked against its size and
  * checksum, then the tar's regular files are taken in order (ustar names with their prefix, GNU long names and pax
  * `path` records); directories, links and other entries are left out, as are macOS resource forks (`._name`), which
  * its tar writes beside each file. Errors are [[ZipArchiveError]]s.
  */
object TarGzArchive {
  private val Block = 512

  /** Whether `bytes` start like a gzip stream. */
  def isGzip(bytes: Array[Byte]): Boolean = bytes.length >= 2 && (bytes(0) & 255) == 0x1f && (bytes(1) & 255) == 0x8b

  private def check(condition: Boolean, reason: String, path: Option[String] = None): Unit =
    if !condition then throw ZipArchiveError(reason, path)

  /** All regular files of the archive by path. */
  def files(bytes: Array[Byte], limits: ZipArchive.Limits)(using ExecutionContext): Future[Vector[(String, Array[Byte])]] =
    Future(member(bytes, limits)).flatMap { (data, size, checksum) =>
      ZipInflater.inflate(data, size).map { tar =>
        check(tar.length == size && ZipArchive.crc32(tar) == checksum, "The gzip stream's size or checksum disagrees.")
        entries(tar, limits)
      }
    }

  /** The DEFLATE data of the single gzip member, with its expanded size and CRC-32 from the trailer. */
  private def member(bytes: Array[Byte], limits: ZipArchive.Limits): (Array[Byte], Int, Int) = {
    check(bytes.length <= limits.maxArchiveBytes, s"The archive exceeds ${limits.maxArchiveBytes / (1024 * 1024)} MiB.")
    check(isGzip(bytes) && bytes.length >= 18 && bytes(2) == 8, "Not a gzip (DEFLATE) stream.")

    def u16(at: Int): Int = {
      check(at + 2 <= bytes.length, "Truncated gzip stream."); (bytes(at) & 255) | ((bytes(at + 1) & 255) << 8)
    }

    def u32(at: Int): Long = u16(at).toLong | (u16(at + 2).toLong << 16)

    def afterZero(at: Int): Int = {
      val end = bytes.indexOf(0.toByte, at)
      check(end >= 0, "Truncated gzip header.")
      end + 1
    }

    val flags = bytes(3) & 255
    val extra = if (flags & 4) != 0 then 12 + u16(10) else 10
    val name = if (flags & 8) != 0 then afterZero(extra) else extra
    val comment = if (flags & 16) != 0 then afterZero(name) else name
    val start = if (flags & 2) != 0 then comment + 2 else comment
    val end = bytes.length - 8
    check(start <= end, "Truncated gzip stream.")
    val size = u32(end + 4)
    check(size <= limits.maxArchiveBytes, s"The expanded archive exceeds ${limits.maxArchiveBytes / (1024 * 1024)} MiB.")
    (bytes.slice(start, end), size.toInt, u32(end).toInt)
  }

  private def text(tar: Array[Byte], at: Int, length: Int): String = {
    val field = tar.slice(at, at + length)
    new String(field.takeWhile(_ != 0), UTF_8)
  }

  private def octal(tar: Array[Byte], at: Int, length: Int): Long = {
    val digits = text(tar, at, length).trim
    check(digits.forall(c => c >= '0' && c <= '7'), "Unsupported tar entry size.")
    if digits.isEmpty then 0L else java.lang.Long.parseLong(digits, 8)
  }

  /** The pax record `path`, if `records` has one. */
  private def paxPath(records: String): Option[String] =
    records.split('\n').iterator.map(_.dropWhile(_ != ' ').drop(1)).collectFirst { case s"path=$path" => path }

  private def entries(tar: Array[Byte], limits: ZipArchive.Limits): Vector[(String, Array[Byte])] = {
    @annotation.tailrec
    def read(at: Int, longName: Option[String], total: Long, found: Vector[(String, Array[Byte])]): Vector[(String, Array[Byte])] =
      if at + Block > tar.length || tar.slice(at, at + Block).forall(_ == 0) then found
      else {
        val size = octal(tar, at + 124, 12)
        check(size <= limits.maxFileBytes, "A file of the archive is too large.")
        val start = at + Block
        check(start + size <= tar.length, "Truncated tar archive.")
        val content = tar.slice(start, start + size.toInt)
        val next = start + ((size.toInt + Block - 1) / Block) * Block
        val prefix = if text(tar, at + 257, 6) == "ustar" then text(tar, at + 345, 155) else ""
        val header = Seq(prefix, text(tar, at, 100)).filter(_.nonEmpty).mkString("/")
        tar(at + 156).toChar match {
          case 'L' => read(next, Some(new String(content, UTF_8).takeWhile(_ != 0)), total, found)
          case 'x' => read(next, paxPath(new String(content, UTF_8)), total, found)
          case '0' | '\u0000' | '7' =>
            val path = longName.getOrElse(header).stripPrefix("./")
            check(ZipArchive.isSafe(path), s"Unsafe archive path: $path", Some(path))
            check(!found.exists(_._1 == path), s"Duplicate archive path: $path", Some(path))
            check(found.size < limits.maxEntries, "The archive has too many entries.")
            check(total + size <= limits.maxArchiveBytes, "The expanded archive is too large.")
            if path.split('/').last.startsWith("._") then read(next, None, total, found)
            else read(next, None, total + size, found :+ (path -> content))
          case _ => read(next, None, total, found)
        }
      }

    read(0, None, 0L, Vector.empty)
  }
}
