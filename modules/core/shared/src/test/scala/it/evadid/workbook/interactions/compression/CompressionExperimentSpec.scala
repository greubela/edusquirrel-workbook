package it.evadid.workbook.interactions.compression

import it.evadid.workbook.abstractions.ElementId

import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.serialization.WorkbookElementFactory
import upickle.default.*

class CompressionExperimentSpec extends munit.FunSuite {
  test("video sizing converts megabits to decimal megabytes and handles exact capacity") {
    val video = VideoBudget(5, 300, 10, 2000)
    assertEquals(video.megabytes, 1875.0)
    assertEquals(video.percentOfCapacity, 93.75)
    assertEquals(video.videosThatFit, 10)
    assertEquals(VideoBudget(8, 1, 1, 1).videosThatFit, 1, "exactly full")
    intercept[IllegalArgumentException](VideoBudget(Double.NaN))
    intercept[IllegalArgumentException](VideoBudget(copies = 0))
  }
  test("RLE preserves Unicode, whitespace and empty text and accounts for multidigit counts") {
    for (text <- List("", "AAABBBCCDDDDDA", "😀😀üü\n\n  ", "A" * 12))
      assertEquals(CompressionAlgorithms.decodeRuns(CompressionAlgorithms.runs(text)), text)
    assertEquals(CompressionAlgorithms.runs("😀😀A"), List(CharacterRun("😀", 2), CharacterRun("A", 1)))
    assertEquals((RunLengthText("A" * 12).originalCharacters, RunLengthText("A" * 12).encodedCharacters), (12, 2))
    assertEquals((RunLengthText("ÄÄB").originalCharacters, RunLengthText("ÄÄB").encodedCharacters), (3, 4), "characters, not UTF-8 bytes")
    assertEquals((RunLengthText("A" * 12).savedPercent, RunLengthText("ÄÄB").savedPercent, RunLengthText("").savedPercent), (83, -33, 0))
  }
  test("dictionary steps preserve spacing and punctuation and count the encoded characters") {
    val text = "Ein Wort,\nEin Wort,  [1]"
    val total = CompressionAlgorithms.wordCount(text)
    val full = CompressionAlgorithms.dictionary(text, total)
    assertEquals(full.decoded, text)
    assertEquals(CompressionAlgorithms.dictionary(text, 1).display, "Ein ")
    assertEquals(CompressionAlgorithms.dictionary(text, 3).display, "Ein Wort,\nW1 ")
    assertEquals(full.dictionary, List("Ein", "Wort,", "[1]"))
    assertEquals(full.display, "Ein Wort,\nW1 W2  [1]")
    assertEquals(full.displayCharacters, 20)
    assertEquals(CompressionAlgorithms.dictionary("", 0).displayCharacters, 0)
    intercept[IllegalArgumentException](DictionaryText(text, total + 1))
  }
  test("one password bit changes exactly one byte and can be restored") {
    val original = TextBits("ABC")
    for (i <- 0 until 24) {
      val changed = original.copy(flippedBit = Some(i))
      assertEquals(original.bytes.zip(changed.bytes).count((a, b) => a != b), 1)
      assertEquals(Integer.bitCount(original.bytes(i / 8) ^ changed.bytes(i / 8)), 1)
      assertEquals(changed.copy(flippedBit = None).changed, original.original)
    }
    intercept[IllegalArgumentException](original.copy(flippedBit = Some(24)))
  }
  test("block averaging preserves means, edge blocks and independent luminance/chroma") {
    assertEquals(CompressionAlgorithms.averageBlocks(Vector(0.0, 2.0, 8.0, 2.0, 4.0, 10.0), 3, 2, 2),
      Vector(2.0, 2.0, 9.0, 2.0, 2.0, 9.0))
    val rgb = Vector((255, 0, 0), (0, 255, 0), (0, 0, 255), (255, 255, 255))
    assertEquals(CompressionAlgorithms.imageBlocks(rgb, 2, 2, 1, 1), rgb)
    assertEquals(CompressionAlgorithms.imageBlocks(rgb, 2, 2, 2, 2).distinct.size, 1)
    assert(CompressionAlgorithms.imageBlocks(rgb, 2, 2, 1, 2).distinct.size > 1)
    assertEquals(CompressionAlgorithms.imageBlocks(rgb, 2, 2, 2, 2, separateChannels = false), Vector.fill(4)((128, 128, 128)))
    assertEquals(ImageBlocks("image.jpg").sampleBytes, 1843200)
    assertEquals(ImageBlocks("image.jpg", 64, 64).sampleBytes, 450)
    intercept[IllegalArgumentException](ImageBlocks("image.jpg", 3))
  }
  test("challenges judge their own experiment and photo capacity is decimal") {
    import CompressionChallenge.*
    assertEquals(List(RunLengthSave50, RunLengthNegativeSaving, RunLengthLongRun).map(_.isMet(RunLengthText("A" * 12))), List(true, false, true))
    assertEquals(RunLengthNegativeSaving.isMet(RunLengthText("ABCDE")), true)
    assertEquals(RunLengthLongRun.isMet(ImageBlocks("image.jpg")), false, "another experiment never meets a challenge")
    assertEquals(List(ImageSmallFile, ImageFaceDetails, ImageEyeColour).map(_.isMet(ImageBlocks("image.jpg", 8, 64))), List(true, false, false))
    assertEquals(PhotoBudget(4).count, 500L)
    assertEquals(PhotoBudget(2001).count, 0L)
  }
  test("simulator applies original factors once and preserves metadata until explicitly removed") {
    val file = SimulationFile("note.docx", 10000, "text", List("Autor: Redaktion", "Auflösung: 1×1"))
    val lossless = CompressionSimulation.applyTool(file, "lossless")
    assertEquals(lossless.bytes, 8600L)
    assertEquals(CompressionSimulation.applyTool(lossless, "lossless"), lossless)
    assert(lossless.problematic)
    val converted = CompressionSimulation.applyTool(file, "convert")
    assertEquals(converted.name, "note.txt")
    assertEquals(converted.bytes, 2200L)
    assertEquals(converted.metadata, Nil)
    val raw = CompressionSimulation.applyTool(SimulationFile("a.raw", 10000, "image"), "lossless")
    assertEquals(raw.bytes, 4200L)
    assertEquals(raw.metadata, List("Auflösung: 4032×3024"))
    val encrypted = SimulationFile("a.enc.zip", 10000, "encrypted")
    for tool <- List("convert", "lossy", "lossless") do assertEquals(CompressionSimulation.applyTool(encrypted, tool), encrypted)
  }
  test("every source file and sequential operation agrees with the retained original") {
    val fixtures = read[List[(SimulationFile, List[(String, SimulationFile)])]](OriginalCompressionFixtures.json)
    assertEquals(fixtures.size, 420)
    for (initial, results) <- fixtures; (tool, expected) <- results do
      assertEquals(CompressionSimulation.applyTool(initial, tool), expected, s"${initial.name}, ${initial.applied}, $tool")
  }
  test("archives block concealed metadata, charge overhead, retain counts and count ineffective clicks") {
    val a = SimulationFile("a.txt", 100000000, "text", count = 100)
    val b = SimulationFile("b.mp4", 200000000, "video", List("GPS: Park"))
    val initial = FileSimulation("test", List(a, b))
    val blocked = initial.choose("archive").click(0).click(1).archive
    assert(blocked.error)
    assertEquals(blocked.steps, 0)
    assertEquals(blocked.files, initial.files)
    val cleaned = initial.choose("convert").click(1)
    val archived = cleaned.choose("archive").click(0).click(1).archive
    assertEquals(archived.files.size, 1)
    assertEquals(archived.files.head.bytes, 22000000L + 194000000L + CompressionSimulation.archiveOverhead)
    assertEquals(archived.fileCount, 101)
    assertEquals(archived.files.head.name, "logs_101_dateien.rar")
    assertEquals(archived.steps, 2)
    assert(archived.complete)
    assertEquals(archived.choose("lossy").click(0).steps, 3)
    assertEquals(archived.choose("lossy").click(0).files, archived.files)
    assertEquals(blocked.change, None, "a blocked archive changes nothing")
    assertEquals(cleaned.change, Some(FileChange(initial.bytes - cleaned.bytes, removedMetadata = true)))
    assertEquals(archived.change, Some(FileChange(cleaned.bytes - archived.bytes, removedMetadata = false)))
    assertEquals(archived.choose("lossy").click(0).change, Some(FileChange(0, removedMetadata = false)), "an ineffective click reports no change")
    assertEquals(archived.choose("lossy").change, None, "choosing a measure clears the last change")
    val shares = CompressionSimulation.mapShares(List(a, b, SimulationFile("tiny.txt", 1, "text")))
    assertEqualsDouble(shares.sum, 1.0, 1e-9)
  }
  test("every experiment round-trips definitions and saved values on the shared registry") {
    val examples: List[CompressionExperiment] = List(VideoBudget(), RunLengthText("ää😀"), DictionaryText("Wort Wort", 2),
      TextBits(flippedBit = Some(2)), ImageBlocks("programs/photo.jpg", 2, 4),
      WrittenAnswer("def encode(text):", true), EthicalReflection(Some(2), "Unsicher"), PhotoBudget(), BitComparison(), FileInspection("Sample text", expanded = List("docProps/core.xml")), TransferSimulation(List("a.txt" -> "ä"), 2),
      FileSimulation("test", List(SimulationFile("a.txt", 1000, "text"))), PreviousAnswer(ElementId("answer-intro")))
    for (value <- examples) {
      val exercise = CompressionExperimentInteraction(ElementId("experiment"), LanguageMapContentId("compressionWorkbook/title"), value)
      for (serializer <- List(WorkbookElementFactory.serializerRefBasedJson, WorkbookElementFactory.serializerConstructorLike))
        assertEquals(serializer.deserialize(serializer.serialize(exercise)), exercise)
      val saved = exercise.interactionFormat.stateSerializer
      assertEquals(saved.deserialize(saved.serialize(value)), value)
    }
    val rle = CompressionExperimentInteraction(ElementId("rle"), LanguageMapContentId("compressionWorkbook/title"), RunLengthText())
    intercept[IllegalArgumentException](rle.validateState(rle.interactionFormat.stateSerializer.deserialize(write[CompressionExperiment](VideoBudget()))))
  }

  test("files are transferred one after another while their archive is done before them") {
    val transfer = TransferSimulation(Seq.tabulate(10)(i => s"$i.txt" -> "a"))
    assertEquals((transfer.archivePhase, transfer.filePhase(0), transfer.filePhase(1)), (TransferPhase.Ready, TransferPhase.Allocate, TransferPhase.Ready))
    assertEquals((0 to 4).map(transfer.at(_).filePhase(0)), TransferPhase.working :+ TransferPhase.Done)
    assertEquals(transfer.at(6).filePhase(1), TransferPhase.Copy)
    assertEquals(Seq(1, 5, 19, 20).map(transfer.at(_).archivePhase), Seq(TransferPhase.Allocate, TransferPhase.Open, TransferPhase.Close, TransferPhase.Done))
    assertEquals(transfer.files.indices.map(transfer.at(transfer.lastStep).filePhase).distinct, Seq(TransferPhase.Done))
  }

  test("archive selection toggles without modifying files and requires at least two selections") {
    val files = Seq(SimulationFile("a.txt", 100000000, "text"), SimulationFile("b.bin", 100000000, "binary"))
    val original = FileSimulation("test", files)
    assertEquals(original.click(0), original)
    val selected = original.choose("archive").click(0)
    assertEquals(selected.archive, selected)
    assertEquals(selected.click(0).selected, Seq.empty)
    assertEquals(selected.files, files)
    val archived = selected.click(1).archive
    assertEquals(archived.files.size, 1)
    assertEquals(archived.files.head.count, 2)
    assertEquals(archived.files.head.name, "paket_2_dateien.rar")
    assertEquals(archived.files.head.bytes,
      math.round(100000000 * 0.22 + 100000000 * 0.58 + CompressionSimulation.archiveOverhead))
    assertEquals(archived.steps, 1)
    assertEquals(archived.selected, Seq.empty)
  }
}
