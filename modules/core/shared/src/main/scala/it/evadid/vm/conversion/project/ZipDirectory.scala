package it.evadid.vm.conversion.project

import it.evadid.core.util.InfoUtil
import java.time.{Instant, LocalDateTime}

/** ZIP archives through their central directory, without dependencies, so the browser and the JVM read and write
  * alike. Reading takes the directory rather than scanning local headers: ordinary ZIPs may use data descriptors.
  * Writing stores entries uncompressed with CRC-32 checksums and UTF-8 names; paths ending in `/` are directories.
  */
private[project] object ZipDirectory {
  val MaxFileBytes = 16 * 1024 * 1024
  val MaxArchiveBytes = 64 * 1024 * 1024
  val MaxEntries = 4096

  final case class Entry(id: ModuleIdPathBased, method: Int, checksum: Int, size: Int, compressed: Array[Byte])

  def read(bytes: Array[Byte]): Vector[Entry] = {
    def check(condition: Boolean, reason: String): Unit = if !condition then throw ProjectError(reason)
    def range(at: Int, size: Int): Unit = check(at >= 0 && size >= 0 && at.toLong + size <= bytes.length, "Truncated ZIP archive.")
    def u16(at: Int): Int = { range(at, 2); (bytes(at) & 255) | ((bytes(at + 1) & 255) << 8) }
    def u32(at: Int): Long = u16(at).toLong | (u16(at + 2).toLong << 16)
    def index(at: Int): Int = {
      val value = u32(at)
      check(value <= bytes.length, "ZIP offset or compressed size is outside the archive.")
      value.toInt
    }
    check(bytes.length <= MaxArchiveBytes, "The ZIP archive exceeds 64 MiB.")
    val end = (bytes.length - 22 to (bytes.length - 65557).max(0) by -1).find(at =>
      at >= 0 && u32(at) == 0x06054b50L && at.toLong + 22 + u16(at + 20) == bytes.length)
      .getOrElse(throw ProjectError("The ZIP end directory is missing or malformed."))
    check(u16(end + 4) == 0 && u16(end + 6) == 0 && u16(end + 8) == u16(end + 10), "Split ZIP archives are not supported.")
    val count = u16(end + 10)
    check(count <= MaxEntries, s"The archive contains more than $MaxEntries entries.")
    val centralSize = index(end + 12)
    val centralStart = index(end + 16)
    check(centralStart.toLong + centralSize == end, "The ZIP central directory has an invalid size.")

    @annotation.tailrec
    def entries(at: Int, remaining: Int, total: Long, paths: Set[String], found: Vector[Entry]): Vector[Entry] =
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
        check(size <= MaxFileBytes && total + size <= MaxArchiveBytes, "The expanded ZIP exceeds the project size limits.")
        val nameLength = u16(at + 28)
        val next = at + 46 + nameLength + u16(at + 30) + u16(at + 32)
        check(next <= end, "ZIP entry extends past the central directory.")
        val nameBytes = bytes.slice(at + 46, at + 46 + nameLength)
        val name = ProjectText.decode(nameBytes)
        val directory = name.endsWith("/")
        val id = ModuleIdPathBased(if directory then name.dropRight(1) else name)
        check(!paths(name), s"Duplicate ZIP path: $name")
        check((flags & 1) == 0, s"Encrypted ZIP entry: $name")
        check((flags & 0x800) != 0 || nameBytes.forall(_ >= 0), s"Non-ASCII ZIP paths must declare UTF-8: $name")
        check(method == 0 || method == 8, s"Unsupported ZIP compression method $method for $name")
        check(u16(at + 34) == 0, "Split ZIP archives are not supported.")
        check(((u32(at + 38) >>> 16) & 0xF000) != 0xA000, s"Symbolic links are not project modules: $name")
        check(!directory || size == 0, s"A ZIP directory has file contents: $name")
        val local = index(at + 42)
        range(local, 30)
        check(u32(local) == 0x04034b50L && u16(local + 6) == flags && u16(local + 8) == method, s"ZIP local header disagrees for $name")
        val localNameLength = u16(local + 26)
        val data = local + 30 + localNameLength + u16(local + 28)
        check(data.toLong + compressedSize <= centralStart, s"ZIP data overlaps the directory: $name")
        check(java.util.Arrays.equals(nameBytes, bytes.slice(local + 30, local + 30 + localNameLength)), s"ZIP file names disagree for $name")
        entries(next, remaining - 1, total + size, paths + name,
          if directory then found else found :+ Entry(id, method, checksum, size.toInt, bytes.slice(data, data + compressedSize)))
      }
    entries(centralStart, count, 0, Set.empty, Vector.empty)
  }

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
    * times have no zone. Suitable for small projects: no ZIP64.
    */
  def write(files: Seq[(String, Array[Byte])], modified: Instant): Array[Byte] = {
    require(files.size < 0xFFFF, "Too many entries for a ZIP archive without ZIP64.")
    require(files.map(_._1).distinct.size == files.size, "Archive paths must be unique.")
    files.foreach((path, _) => require(path.nonEmpty && !path.startsWith("/") && !path.split('/').contains(".."), s"Invalid archive path: $path"))
    val (date, time) = dosDateTime(InfoUtil.localDateTime(modified))
    val prepared = files.map { (path, content) =>
      val name = ProjectText.encode(path)
      val data = if path.endsWith("/") then Array.emptyByteArray else content
      // Version needed, UTF-8 names flag, stored, time, date, CRC, both sizes, name length, no extra field.
      val header = Array.concat(le16(20), le16(0x0800), le16(0), le16(time), le16(date), le32(crc32(data)),
        le32(data.length), le32(data.length), le16(name.length), le16(0))
      (path.endsWith("/"), name, data, header)
    }
    val locals = prepared.map((_, name, data, header) => Array.concat(le32(0x04034b50), header, name, data))
    val offsets = locals.scanLeft(0L)(_ + _.length)
    require(offsets.last < 0xFFFFFFFFL, "The archive exceeds 4 GiB.")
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
