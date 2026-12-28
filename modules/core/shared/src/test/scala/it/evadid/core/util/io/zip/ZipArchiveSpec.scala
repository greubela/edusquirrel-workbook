package it.evadid.core.util.io.zip

import it.evadid.core.util.io.zip.ZipResults.orFail

import munit.FunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.time.{Instant, LocalDateTime, ZoneOffset}
import scala.concurrent.ExecutionContext.Implicits.global
import it.evadid.core.util.time.LocalZone

class ZipArchiveSpec extends FunSuite {
  private val time = Instant.parse("2026-01-01T00:00:00Z")
  private val limits = ZipArchive.Limits.Projects

  private def bytes(text: String): Array[Byte] = text.getBytes(UTF_8)

  test("truncated archives, unsafe names and encrypted entries fail at the ZIP boundary") {
    val archive = ZipArchive.write(Seq("x.py" -> bytes("x")), time).orFail
    for size <- Seq(0, 3, 21, archive.length - 1) do assert(ZipArchive.entries(archive.take(size), limits).isLeft, size)
    val bad = archive.clone()
    bad(30) = '/'.toByte
    val central = (0 until archive.length - 4).find(i => archive.slice(i, i + 4).sameElements(Array[Byte](0x50, 0x4b, 1, 2))).get
    bad(central + 46) = '/'.toByte
    assert(ZipArchive.entries(bad, limits).isLeft)
    val encrypted = archive.clone()
    encrypted(central + 8) = (encrypted(central + 8) | 1).toByte
    assert(ZipArchive.entries(encrypted, limits).isLeft)
    assert(ZipArchive.entries(archive, limits.copy(maxFileBytes = 0)).isLeft)
  }

  test("CRC-32 matches the standard check value and written archives read back file by file") {
    assertEquals(ZipArchive.crc32(bytes("123456789")), 0xCBF43926)
    assertEquals(ZipArchive.crc32(Array.emptyByteArray), 0)
    val archive = ZipArchive.write(Seq("p/" -> Array.emptyByteArray, "p/Grüße.py" -> bytes("äöü\n")), time).orFail
    ZipArchive.files(archive, limits).map(files =>
      assertEquals(files.map((path, content) => path -> new String(content, UTF_8)), Vector("p/Grüße.py" -> "äöü\n"),
        "the directory entry is no file"))
  }

  test("writing rejects duplicate and unsafe paths") {
    assertEquals(ZipArchive.write(Seq("a" -> Array[Byte](1), "a" -> Array[Byte](2)), time).left.map(_.path), Left(Some("a")))
    Seq("../escape", "/absolute", "a//b").foreach(path =>
      assertEquals(ZipArchive.write(Seq(path -> Array.emptyByteArray), time).left.map(_.path), Left(Some(path))))
  }

  test("archives store the modification time as the viewer's local time and are reproducible") {
    val entries = Seq("a.txt" -> bytes("a"))
    val local = LocalZone.instantOf(LocalDateTime.of(2026, 11, 20, 13, 45, 30))
    val archive = ZipArchive.write(entries, local).orFail

    def u16(at: Int) = (archive(at) & 0xFF) | ((archive(at + 1) & 0xFF) << 8)

    assertEquals(u16(10), (13 << 11) | (45 << 5) | 15)
    assertEquals(u16(12), ((2026 - 1980) << 9) | (11 << 5) | 20)
    assertEquals(ZipArchive.write(entries, local).orFail.toSeq, archive.toSeq)
    val early = ZipArchive.write(entries, LocalDateTime.of(1970, 1, 1, 0, 0).toInstant(ZoneOffset.UTC)).orFail
    assertEquals((early(12) & 0xFF) | ((early(13) & 0xFF) << 8), (1 << 5) | 1, "dates before 1980 become 1980-01-01")
  }
}
