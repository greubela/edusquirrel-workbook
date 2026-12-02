package it.evadid.vm.conversion.project

/** Reads the ZIP directory rather than scanning local headers: ordinary ZIPs may use data descriptors. */
private[project] object ZipDirectory {
  val MaxFileBytes = 16 * 1024 * 1024
  val MaxArchiveBytes = 64 * 1024 * 1024
  val MaxEntries = 4096

  final case class Entry(id: ModuleId, method: Int, checksum: Int, size: Int, compressed: Array[Byte])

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
        val id = ModuleId(if directory then name.dropRight(1) else name)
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
}
