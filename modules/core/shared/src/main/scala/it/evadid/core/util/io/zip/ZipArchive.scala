package it.evadid.core.util.io.zip

import it.evadid.core.util.time.InfoUtil

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Instant, LocalDateTime}
import java.util.Arrays
import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.NonFatal

/** A ZIP archive that cannot be read or written; `path` names the entry concerned. */
final case class ZipArchiveError(message: String, path: Option[String] = None, underlying: Option[Throwable] = None)
  extends IllegalArgumentException(message, underlying.orNull)

/** ZIP archives through their central directory, without dependencies, so the browser and the JVM read and write
  * alike. Reading takes the directory rather than scanning local headers: ordinary ZIPs may use data descriptors.
  * Writing stores entries uncompressed with CRC-32 checksums and UTF-8 names, in their order (an OpenDocument file's
  * `mimetype` first, as that format asks); paths ending in `/` are directories. Users: programming projects
  * (`ProjectCodec`), submission reviews and the network trainer's data sets.
  */
object ZipArchive {

  /** What a reader accepts: the size of one expanded file, of the archive and of all expanded files, and the number
    * of entries.
    */
  final case class Limits(maxFileBytes: Int, maxArchiveBytes: Int, maxEntries: Int)

  object Limits {
    val Projects: Limits = Limits(16 * 1024 * 1024, 64 * 1024 * 1024, 4096)
  }

  /** A file of the archive as stored: read its content with [[content]]. */
  final case class Entry(path: String, method: Int, checksum: Int, size: Int, compressed: Array[Byte])

  private[zip] def check(condition: Boolean, reason: String, path: Option[String] = None): Unit =
    if !condition then throw ZipArchiveError(reason, path)

  /** The unsigned little-endian 16-bit value at `at`, as ZIP and gzip store their numbers; `truncated` is the error when
    * the bytes end before it.
    */
  private[zip] def u16(bytes: Array[Byte], at: Int, truncated: String): Int = {
    check(at >= 0 && at.toLong + 2 <= bytes.length, truncated)
    (bytes(at) & 255) | ((bytes(at + 1) & 255) << 8)
  }

  /** The unsigned little-endian 32-bit value at `at`, see [[u16]]. */
  private[zip] def u32(bytes: Array[Byte], at: Int, truncated: String): Long =
    u16(bytes, at, truncated).toLong | (u16(bytes, at + 2, truncated).toLong << 16)

  private def decodeName(bytes: Array[Byte]): String = {
    val text = new String(bytes, UTF_8)
    check(Arrays.equals(text.getBytes(UTF_8), bytes), "A ZIP path is not valid UTF-8.")
    text
  }

  /** A relative path without empty, `.` or `..` segments, backslashes, drive letters or control characters. */
  private[zip] def isSafe(path: String): Boolean = {
    val segments = path.split("/", -1).toSeq
    path.nonEmpty && !path.contains('\\') && !path.exists(_ < ' ') && !segments.head.contains(':') &&
      segments.forall(segment => segment.nonEmpty && segment != "." && segment != "..")
  }

  /** The archive's files, directories left out, compressed as stored; or why `bytes` is no archive this reader takes. */
  def entries(bytes: Array[Byte], limits: Limits): Either[ZipArchiveError, Vector[Entry]] =
    try Right(checkedEntries(bytes, limits))
    catch case error: ZipArchiveError => Left(error)

  private def checkedEntries(bytes: Array[Byte], limits: Limits): Vector[Entry] = {
    def range(at: Int, size: Int): Unit = check(at >= 0 && size >= 0 && at.toLong + size <= bytes.length, "Truncated ZIP archive.")

    def u16(at: Int): Int = ZipArchive.u16(bytes, at, "Truncated ZIP archive.")

    def u32(at: Int): Long = ZipArchive.u32(bytes, at, "Truncated ZIP archive.")

    def index(at: Int): Int = {
      val value = u32(at)
      check(value <= bytes.length, "ZIP offset or compressed size is outside the archive.")
      value.toInt
    }

    check(bytes.length <= limits.maxArchiveBytes, s"The ZIP archive exceeds ${limits.maxArchiveBytes / (1024 * 1024)} MiB.")
    val end = (bytes.length - 22 to (bytes.length - 65557).max(0) by -1).find(at =>
        at >= 0 && u32(at) == 0x06054b50L && at.toLong + 22 + u16(at + 20) == bytes.length)
      .getOrElse(throw ZipArchiveError("The ZIP end directory is missing or malformed."))
    check(u16(end + 4) == 0 && u16(end + 6) == 0 && u16(end + 8) == u16(end + 10), "Split ZIP archives are not supported.")
    val count = u16(end + 10)
    check(count <= limits.maxEntries, s"The archive contains more than ${limits.maxEntries} entries.")
    val centralSize = index(end + 12)
    val centralStart = index(end + 16)
    check(centralStart.toLong + centralSize == end, "The ZIP central directory has an invalid size.")

    @annotation.tailrec
    def read(at: Int, remaining: Int, total: Long, paths: Set[String], found: Vector[Entry]): Vector[Entry] =
      if remaining == 0 then {
        check(at == end, "The ZIP entry count disagrees with its directory.")
        found
      } else {
        range(at, 46)
        check(u32(at) == 0x02014b50L, "Invalid ZIP directory entry.")
        val flags = u16(at + 8)
        val method = u16(at + 10)
        val checksum = u32(at + 16).toInt
        val compressedSize = index(at + 20)
        val size = u32(at + 24)
        check(size <= limits.maxFileBytes && total + size <= limits.maxArchiveBytes, "The expanded ZIP exceeds its size limits.")
        val nameLength = u16(at + 28)
        val next = at + 46 + nameLength + u16(at + 30) + u16(at + 32)
        check(next <= end, "ZIP entry extends past the central directory.")
        val nameBytes = bytes.slice(at + 46, at + 46 + nameLength)
        val name = decodeName(nameBytes)
        val directory = name.endsWith("/")
        val path = if directory then name.dropRight(1) else name
        check(isSafe(path), s"Unsafe ZIP path: $name", Some(name))
        check(!paths(name), s"Duplicate ZIP path: $name", Some(name))
        check((flags & 1) == 0, s"Encrypted ZIP entry: $name", Some(name))
        check((flags & 0x800) != 0 || nameBytes.forall(_ >= 0), s"Non-ASCII ZIP paths must declare UTF-8: $name", Some(name))
        check(method == 0 || method == 8, s"Unsupported ZIP compression method $method for $name", Some(name))
        check(u16(at + 34) == 0, "Split ZIP archives are not supported.")
        check(((u32(at + 38) >>> 16) & 0xF000) != 0xA000, s"Symbolic links are not supported: $name", Some(name))
        check(!directory || size == 0, s"A ZIP directory has file contents: $name", Some(name))
        val local = index(at + 42)
        range(local, 30)
        check(u32(local) == 0x04034b50L && u16(local + 6) == flags && u16(local + 8) == method, s"ZIP local header disagrees for $name", Some(name))
        val localNameLength = u16(local + 26)
        val data = local + 30 + localNameLength + u16(local + 28)
        check(data.toLong + compressedSize <= centralStart, s"ZIP data overlaps the directory: $name", Some(name))
        check(Arrays.equals(nameBytes, bytes.slice(local + 30, local + 30 + localNameLength)), s"ZIP file names disagree for $name", Some(name))
        read(next, remaining - 1, total + size, paths + name,
          if directory then found else found :+ Entry(path, method, checksum, size.toInt, bytes.slice(data, data + compressedSize)))
      }

    read(centralStart, count, 0, Set.empty, Vector.empty)
  }

  /** `entry`'s content, decompressed and checked against its size and checksum. */
  def content(entry: Entry)(using ExecutionContext): Future[Array[Byte]] = {
    val expanded = if entry.method == 0 then Future.successful(entry.compressed) else ZipInflater.inflate(entry.compressed, entry.size)
    expanded.recoverWith { case NonFatal(error) =>
      val reason = Option(error.getMessage).getOrElse(error.getClass.getSimpleName).take(200)
      Future.failed(ZipArchiveError(s"Cannot decompress ${entry.path}: $reason", Some(entry.path), Some(error)))
    }.map { content =>
      check(content.length == entry.size && crc32(content) == entry.checksum, s"ZIP size or checksum disagrees for ${entry.path}", Some(entry.path))
      content
    }
  }

  /** All files of the archive by path, decompressed one after the other. */
  def files(bytes: Array[Byte], limits: Limits)(using ExecutionContext): Future[Vector[(String, Array[Byte])]] =
    Future.fromTry(entries(bytes, limits).toTry).flatMap(_.foldLeft(Future.successful(Vector.empty[(String, Array[Byte])])) { (previous, entry) =>
      previous.flatMap(files => content(entry).map(content => files :+ (entry.path -> content)))
    })

  private val crcTable: Array[Int] = Array.tabulate(256) { n =>
    (0 until 8).foldLeft(n)((c, _) => if (c & 1) != 0 then 0xEDB88320 ^ (c >>> 1) else c >>> 1)
  }

  def crc32(bytes: Array[Byte]): Int =
    ~bytes.foldLeft(0xFFFFFFFF)((crc, byte) => crcTable((crc ^ byte) & 0xFF) ^ (crc >>> 8))

  /** MS-DOS date and time; ZIP cannot represent years before 1980. */
  private def dosDateTime(time: LocalDateTime): (Int, Int) = {
    val t = if time.getYear < 1980 then LocalDateTime.of(1980, 1, 1, 0, 0) else time
    (((t.getYear - 1980) << 9) | (t.getMonthValue << 5) | t.getDayOfMonth,
      (t.getHour << 11) | (t.getMinute << 5) | (t.getSecond / 2))
  }

  private def le16(value: Int): Array[Byte] = Array(value.toByte, (value >>> 8).toByte)

  private def le32(value: Int): Array[Byte] = le16(value & 0xFFFF) ++ le16(value >>> 16)

  /** `files` (path, content) as a ZIP in their order, modified at `modified` in the viewer's local time, as ZIP (DOS)
    * times have no zone; or why they cannot be one. Suitable for small archives: no ZIP64.
    */
  def write(files: Seq[(String, Array[Byte])], modified: Instant): Either[ZipArchiveError, Array[Byte]] = {
    val paths = files.map(_._1)
    for {
      _ <- Either.cond(files.size < 0xFFFF, (), ZipArchiveError("Too many entries for a ZIP archive without ZIP64."))
      _ <- paths.diff(paths.distinct).headOption.toLeft(()).left.map(path => ZipArchiveError("Archive paths must be unique.", Some(path)))
      _ <- paths.find(path => !isSafe(path.stripSuffix("/"))).toLeft(()).left.map(path => ZipArchiveError(s"Invalid archive path: $path", Some(path)))
      bytes <- written(files, modified).toRight(ZipArchiveError("The archive exceeds 4 GiB."))
    } yield bytes
  }

  private def written(files: Seq[(String, Array[Byte])], modified: Instant): Option[Array[Byte]] = {
    val (date, time) = dosDateTime(InfoUtil.localDateTime(modified))
    val prepared = files.map { (path, content) =>
      val name = path.getBytes(UTF_8)
      val data = if path.endsWith("/") then Array.emptyByteArray else content
      // Version needed, UTF-8 names flag, stored, time, date, CRC, both sizes, name length, no extra field.
      val header = Array.concat(le16(20), le16(0x0800), le16(0), le16(time), le16(date), le32(crc32(data)),
        le32(data.length), le32(data.length), le16(name.length), le16(0))
      (path.endsWith("/"), name, data, header)
    }
    val locals = prepared.map((_, name, data, header) => Array.concat(le32(0x04034b50), header, name, data))
    val offsets = locals.scanLeft(0L)(_ + _.length)
    Option.when(offsets.last < 0xFFFFFFFFL) {
      val central = prepared.zip(offsets).map { case ((directory, name, _, header), offset) =>
        // Version made by, the shared header, no comment, disk 0, no internal attributes, directory flag, offset.
        Array.concat(le32(0x02014b50), le16(20), header, le16(0), le16(0), le16(0),
          le32(if directory then 0x10 else 0), le32(offset.toInt), name)
      }
      val directory = Array.concat(central *)
      val end = Array.concat(le32(0x06054b50), le16(0), le16(0), le16(files.size), le16(files.size),
        le32(directory.length), le32(offsets.last.toInt), le16(0))
      Array.concat(Array.concat(locals *), directory, end)
    }
  }
}
