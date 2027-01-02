package it.evadid.workbook.interactions.compression

import it.evadid.workbook.abstractions.ElementId

import it.evadid.workbook.interactions.text.UnicodeText
import it.evadid.core.datastructures.language.LanguageMapContentId
import upickle.default.*

import scala.annotation.tailrec
import scala.collection.immutable.ArraySeq
import upickle.implicits.key

/** Persisted experiment settings; computed results and browser resources are not learner state. */
sealed trait CompressionExperiment derives ReadWriter

/** An experiment that runs step by step: its answer is the step reached, from 0 to `lastStep`. */
trait SteppedExperiment {
  def step: Int

  def lastStep: Int

  /** The experiment after `step` steps. */
  def at(step: Int): CompressionExperiment
}

@key("VideoBudget")
case class VideoBudget(bitrateMbps: Double = 5, durationSeconds: Int = 300, copies: Int = 1, capacityMB: Int = 2000)
  extends CompressionExperiment derives ReadWriter {
  require(bitrateMbps.isFinite && bitrateMbps > 0 && bitrateMbps <= 10000)
  require(durationSeconds >= 1 && durationSeconds <= 86400 && copies >= 1 && copies <= 10000)
  require(capacityMB >= 1 && capacityMB <= 1000000)

  def megabytes: Double = bitrateMbps * durationSeconds * copies / 8

  /** The share of the card all copies take, in percent; above 100 they do not fit. */
  def percentOfCapacity: Double = megabytes / capacityMB * 100

  /** How many videos of this length and quality fit on the card. */
  def videosThatFit: Int = math.floor(capacityMB / (bitrateMbps * durationSeconds / 8)).toInt
}

@key("RunLengthText")
case class RunLengthText(text: String = "AAABBBCCDDDDDA") extends CompressionExperiment derives ReadWriter {
  require(text.length <= 2000)

  def runs: Seq[CharacterRun] = CompressionAlgorithms.runs(text)

  /** The text's length in characters, as the learner counts them. */
  def originalCharacters: Int = UnicodeText.characters(text).size

  /** Each run is a tuple of a character and its count, counted as two characters. */
  def encodedCharacters: Int = runs.size * 2

  /** The characters saved, in percent of the original; negative when the encoding is longer. */
  def savedPercent: Int = if originalCharacters == 0 then 0 else math.round((originalCharacters - encodedCharacters) * 100.0 / originalCharacters).toInt
}

@key("DictionaryText")
case class DictionaryText(text: String, step: Int = 0) extends CompressionExperiment, SteppedExperiment derives ReadWriter {
  require(text.length <= 2000 && step >= 0 && step <= lastStep)

  /** A step codes a word. */
  def lastStep: Int = CompressionAlgorithms.wordCount(text)

  def at(step: Int): DictionaryText = copy(step = step)

  /** The text's length in characters, as the learner counts them. */
  def originalCharacters: Int = UnicodeText.characters(text).size
}

@key("TextBits")
case class TextBits(original: String = "Passwort!", flippedBit: Option[Int] = None)
  extends CompressionExperiment derives ReadWriter {
  require(original.nonEmpty && original.length <= 32 && original.forall(c => c >= ' ' && c <= '~'))
  require(flippedBit.forall(i => i >= 0 && i < original.length * 8))

  def bytes: Seq[Int] = original.zipWithIndex.map { (c, index) =>
    c.toInt ^ flippedBit.filter(_ / 8 == index).map(i => 1 << (7 - i % 8)).getOrElse(0)
  }.toList

  def changed: String = bytes.map(_.toChar).mkString
}

@key("ImageBlocks")
case class ImageBlocks(imageResource: String, luminanceBlock: Int = 1, chromaBlock: Int = 1, separateChannels: Boolean = true, imageWidth: Int = 960, imageHeight: Int = 640, zoom: Int = 100, comparison: Option[ImageFileComparison] = None)
  extends CompressionExperiment derives ReadWriter {
  require(imageResource.nonEmpty && List(luminanceBlock, chromaBlock).forall(CompressionAlgorithms.blockSizes.contains))
  require(separateChannels || luminanceBlock == chromaBlock)
  require(imageWidth >= 1 && imageHeight >= 1 && zoom >= 100 && zoom <= 400)

  def samples(block: Int): Int = ((imageWidth + block - 1) / block) * ((imageHeight + block - 1) / block)

  def sampleBytes: Int = samples(luminanceBlock) + 2 * samples(chromaBlock)

  def estimatePercent: Int = math.round(100.0 * 16 / (luminanceBlock * chromaBlock + 15)).toInt
}

case class ImageFileComparison(textBytes: Int, imageBytes: Int) derives ReadWriter {
  require(textBytes >= 0 && imageBytes > 0)
}

case class CharacterRun(symbol: String, count: Int) derives upickle.default.ReadWriter

case class DictionaryToken(literal: Option[String], reference: Option[Int]) derives upickle.default.ReadWriter

case class DictionaryResult(dictionary: Seq[String], encoded: Seq[DictionaryToken]) derives upickle.default.ReadWriter {
  def decoded: String = encoded.map(t => t.literal.getOrElse(dictionary(t.reference.get - 1))).mkString

  def display: String = encoded.map(t => t.literal.getOrElse(s"W${t.reference.get}")).mkString

  /** The encoded text's length in characters, references counted as written (`W12` is three). */
  def displayCharacters: Int = UnicodeText.characters(display).size
}

object CompressionAlgorithms {
  val blockSizes: Seq[Int] = List(1, 2, 4, 8, 16, 32, 64, 128)

  def utf8Bytes(text: String): Int = text.getBytes("UTF-8").length

  def runs(text: String): Seq[CharacterRun] = UnicodeText.characters(text).foldLeft(List.empty[CharacterRun]) { (reversed, c) =>
    reversed match {
      case head :: tail if head.symbol == c.glyph => head.copy(count = head.count + 1) :: tail
      case _ => CharacterRun(c.glyph, 1) :: reversed
    }
  }.reverse

  def decodeRuns(runs: Seq[CharacterRun]): String = runs.map(r => r.symbol * r.count).mkString

  def tokens(text: String): Seq[String] = "\\S+|\\s+".r.findAllIn(text).toList

  def wordCount(text: String): Int = tokens(text).count(!_.forall(_.isWhitespace))

  def dictionary(text: String, steps: Int): DictionaryResult = {
    require(steps >= 0 && steps <= wordCount(text))

    def isWhitespace(token: String): Boolean = token.forall(_.isWhitespace)

    // Encode `steps` words, plus the whitespace that follows the last of them.
    @tailrec
    def encode(remaining: List[String], words: List[String], processed: Int, encoded: Vector[DictionaryToken]): DictionaryResult =
      remaining match {
        case token :: rest if processed < steps || isWhitespace(token) && processed > 0 =>
          if isWhitespace(token) then encode(rest, words, processed, encoded :+ DictionaryToken(Some(token), None))
          else words.indexOf(token) match {
            case -1 => encode(rest, words :+ token, processed + 1, encoded :+ DictionaryToken(Some(token), None))
            case existing => encode(rest, words, processed + 1, encoded :+ DictionaryToken(None, Some(existing + 1)))
          }
        case _ => DictionaryResult(words, encoded.toList)
      }

    encode(tokens(text).toList, Nil, 0, Vector.empty)
  }

  /** Average one row-major channel, retaining partial edge blocks. */
  def averageBlocks(channel: IndexedSeq[Double], width: Int, height: Int, block: Int): IndexedSeq[Double] = {
    require(width > 0 && height > 0 && channel.size == width * height && blockSizes.contains(block))
    val blocksPerRow = (width + block - 1) / block
    val blockRows = (height + block - 1) / block
    val means = ArraySeq.tabulate(blockRows * blocksPerRow) { index =>
      val top = index / blocksPerRow * block;
      val left = index % blocksPerRow * block
      val bottom = math.min(top + block, height);
      val right = math.min(left + block, width)
      val total = (top until bottom).foldLeft(0.0)((rows, y) => (left until right).foldLeft(rows)((sum, x) => sum + channel(y * width + x)))
      total / ((bottom - top) * (right - left))
    }
    ArraySeq.tabulate(width * height)(index => means(index / width / block * blocksPerRow + index % width / block))
  }

  /** The row-major RGB pixels as the image-blocks experiment shows them: with `separateChannels`, brightness averaged in
    * `yBlock`×`yBlock` blocks and colour in `cBlock`×`cBlock` blocks (YCbCr, as JPEG subsamples); otherwise red, green
    * and blue alike in `yBlock` blocks.
    */
  def imageBlocks(rgb: IndexedSeq[(Int, Int, Int)], width: Int, height: Int, yBlock: Int, cBlock: Int,
      separateChannels: Boolean = true): IndexedSeq[(Int, Int, Int)] = {
    def averaged(block: Int)(component: ((Int, Int, Int)) => Double) =
      averageBlocks(ArraySeq.tabulate(rgb.size)(i => component(rgb(i))), width, height, block)

    def clip(value: Double): Int = math.max(0, math.min(255, math.round(value).toInt))

    if separateChannels then {
      val y = averaged(yBlock)((r, g, b) => 0.299 * r + 0.587 * g + 0.114 * b)
      val cb = averaged(cBlock)((r, g, b) => 128 - 0.168736 * r - 0.331264 * g + 0.5 * b)
      val cr = averaged(cBlock)((r, g, b) => 128 + 0.5 * r - 0.418688 * g - 0.081312 * b)
      ArraySeq.tabulate(rgb.size)(i => (clip(y(i) + 1.402 * (cr(i) - 128)),
        clip(y(i) - 0.344136 * (cb(i) - 128) - 0.714136 * (cr(i) - 128)), clip(y(i) + 1.772 * (cb(i) - 128))))
    } else {
      val red = averaged(yBlock)(_._1)
      val green = averaged(yBlock)(_._2)
      val blue = averaged(yBlock)(_._3)
      ArraySeq.tabulate(rgb.size)(i => (clip(red(i)), clip(green(i)), clip(blue(i))))
    }
  }
}


/** Small native activities keep learner values separate from their authored configuration. */
@key("WrittenAnswer")
case class WrittenAnswer(text: String = "", code: Boolean = false) extends CompressionExperiment derives ReadWriter

@key("EthicalReflection")
case class EthicalReflection(selected: Option[Int] = None, reason: String = "") extends CompressionExperiment derives ReadWriter {
  require(selected.forall(i => i >= 0 && i < 3))
}

@key("PhotoBudget")
case class PhotoBudget(photoMB: Double = 4, capacityMB: Int = 2000) extends CompressionExperiment derives ReadWriter {
  require(photoMB.isFinite && photoMB > 0 && photoMB <= 1000000 && capacityMB > 0)

  def count: Long = math.floor(capacityMB / photoMB).toLong
}

@key("BitComparison")
case class BitComparison(password: TextBits = TextBits("M3inGeh3im!"), imageBit: Option[Int] = None,
    passwordFlips: Int = 0, imageFlips: Int = 0) extends CompressionExperiment derives ReadWriter {
  require(imageBit.forall(i => i >= 0 && i < 128 * 128) && passwordFlips >= 0 && imageFlips >= 0)
}

@key("FileInspection")
case class FileInspection(text: String, docxModelBytes: Int = 13460, expanded: Seq[String] = Nil, formattedContent: Option[LanguageMapContentId] = None) extends CompressionExperiment derives ReadWriter {
  require(docxModelBytes > 0)
}

/** Where a transfer is: waiting, in one of its `working` phases or done. */
enum TransferPhase {
  case Ready, Allocate, Open, Copy, Close, Done
}

object TransferPhase {
  val working: Seq[TransferPhase] = Seq(Allocate, Open, Copy, Close)

  /** The phase `steps` steps after a transfer began, each phase taking `stepsPerPhase`; before it began it is ready. */
  def after(steps: Int, stepsPerPhase: Int): TransferPhase =
    if steps < 0 then Ready else working.lift(steps / stepsPerPhase).getOrElse(Done)
}

@key("TransferSimulation")
case class TransferSimulation(files: Seq[(String, String)], step: Int = 0) extends CompressionExperiment, SteppedExperiment derives ReadWriter {
  require(files.nonEmpty && files.size <= 100 && step >= 0 && step <= lastStep)

  /** The files are transferred one after another, a step for each phase. */
  def lastStep: Int = files.size * TransferPhase.working.size

  def at(step: Int): TransferSimulation = copy(step = step)

  /** What happens to file `index`. */
  def filePhase(index: Int): TransferPhase = TransferPhase.after(step - index * TransferPhase.working.size, 1)

  /** What happens to the archive of all files, sent alongside them: one transfer, whose phases take longer than a small
    * file's but which is done long before ten files are.
    */
  def archivePhase: TransferPhase = if step == 0 then TransferPhase.Ready else TransferPhase.after(step, 5)

  def payload: Int = files.map(f => CompressionAlgorithms.utf8Bytes(f._2)).sum
}

@key("FileOverview")
case class FileOverview(scenarios: Seq[FileSimulation], selected: Int = 0) extends CompressionExperiment derives ReadWriter {
  require(scenarios.nonEmpty && selected >= 0 && selected < scenarios.size)
}

case class SimulationFile(name: String, bytes: Long, kind: String, metadata: Seq[String] = Nil, count: Int = 1,
    applied: Seq[String] = Nil) derives ReadWriter {
  require(name.nonEmpty && bytes >= 1 && count >= 1 && applied.distinct == applied)

  def extension: String = name.split('.').last.toLowerCase

  def problematic: Boolean = metadata.exists(CompressionSimulation.problematic)
}

/** What one measure did: the bytes it saved (negative when the files grew) and whether it removed problematic metadata. */
case class FileChange(savedBytes: Long, removedMetadata: Boolean) derives ReadWriter

@key("FileSimulation")
case class FileSimulation(scenario: String, files: Seq[SimulationFile], tutorial: Boolean = false,
    tool: String = "", selected: Seq[Int] = Nil, steps: Int = 0, hovered: Boolean = false,
    chosenTool: Boolean = false, clickedFile: Boolean = false, error: Boolean = false,
    change: Option[FileChange] = None) extends CompressionExperiment derives ReadWriter {
  require(files.nonEmpty && files.size <= 100 && steps >= 0)
  require(("" :: CompressionSimulation.tools).contains(tool))
  require(selected.distinct == selected && selected.forall(i => i >= 0 && i < files.size))

  def bytes: Long = files.map(_.bytes).sum

  def fileCount: Int = files.map(_.count).sum

  def hasProblematicMetadata: Boolean = files.exists(_.problematic)

  def complete: Boolean = steps > 0 && bytes <= CompressionSimulation.capacity && !hasProblematicMetadata

  def choose(next: String): FileSimulation = {
    require(CompressionSimulation.tools.contains(next))
    copy(tool = next, selected = Nil, chosenTool = true, error = false, change = None)
  }

  def click(index: Int): FileSimulation = {
    require(index >= 0 && index < files.size)
    if tool.isEmpty then this
    else if tool == "archive" then copy(selected = if selected.contains(index) then selected.filterNot(_ == index) else selected :+ index, clickedFile = true, error = false, change = None)
    else changed(copy(files = files.updated(index, CompressionSimulation.applyTool(files(index), tool)), steps = steps + 1, clickedFile = true, error = false))
  }

  def archive: FileSimulation = {
    if selected.size < 2 then this
    else {
      val picked = selected.map(files)
      if picked.exists(_.problematic) then copy(error = true, change = None)
      else {
        val count = picked.map(_.count).sum
        val name = if count > picked.size then s"logs_${count}_dateien.rar" else s"paket_${count}_dateien.rar"
        val bytes = math.round(picked.map(f => f.bytes * archivedFraction(f)).sum + CompressionSimulation.archiveOverhead)
        changed(copy(files = files.zipWithIndex.filterNot(f => selected.contains(f._2)).map(_._1) :+ SimulationFile(name, bytes, "archive", count = count),
          selected = Nil, steps = steps + 1, error = false))
      }
    }
  }

  /** The step from this state to `next`, recorded on `next` so the learner sees what the last measure did. */
  private def changed(next: FileSimulation): FileSimulation =
    next.copy(change = Some(FileChange(bytes - next.bytes, files.count(_.problematic) > next.files.count(_.problematic))))

  /** Text compresses well in an archive; video, encrypted data and JPEG images hardly at all. */
  private def archivedFraction(file: SimulationFile): Double =
    if file.kind == "text" || List("txt", "csv").contains(file.extension) then 0.22
    else if List("video", "encrypted").contains(file.kind) || List("mp4", "jpg", "jpeg").contains(file.extension) then 0.97
    else 0.58
}

object CompressionSimulation {
  val capacity: Long = 16L * 1024 * 1024 * 1024
  val archiveOverhead: Long = 48L * 1024 * 1024
  val tools = List("convert", "lossless", "lossy", "archive")

  /** Each file's share of the storage map's width: a minimum (larger for groups) so that small files stay visible and
    * clickable, plus its share of the bytes in the rest; the minimums together take at most half of the width.
    */
  def mapShares(files: Seq[SimulationFile]): Seq[Double] = {
    val total = math.max(1L, files.map(_.bytes).sum).toDouble
    val wanted = files.map(f => if f.count > 1 then 0.14 else 0.04)
    val minimums = wanted.map(_ * math.min(1.0, 0.5 / wanted.sum))
    val rest = 1 - minimums.sum
    files.zip(minimums).map((f, minimum) => minimum + rest * f.bytes / total)
  }

  /** A size in steps of 1024, named GB, MB and KB, with one decimal unless it is whole. */
  def sizeLabel(bytes: Long): String = {
    def scaled(unit: Long, name: String) = f"${bytes.toDouble / unit}%.1f".stripSuffix(".0") + s" $name"
    if bytes >= 1024L * 1024 * 1024 then scaled(1024L * 1024 * 1024, "GB")
    else if bytes >= 1024 * 1024 then scaled(1024 * 1024, "MB")
    else if bytes >= 1024 then scaled(1024, "KB") else s"$bytes Bytes"
  }

  /** The file extensions of the scenarios' file types, in the order of their explanations. */
  val fileTypeExtensions: Seq[String] = List(".mp4", ".txt", ".csv", ".docx", ".raw", ".tiff", ".psd", ".enc + .7z / .zip / .rar")

  def problematic(value: String): Boolean = {
    val s = value.toLowerCase
    (s.startsWith("autor:") && !s.contains("unbekannt")) || List("gps", "bearbeitet von", "kamera-id", "verzeichnis", "inhalt:", "bearbeitungshistorie", "kommentar").exists(s.contains)
  }

  def applyTool(file: SimulationFile, tool: String): SimulationFile = {
    val ext = file.extension
    if file.kind == "encrypted" || file.kind == "archive" || file.applied.contains(tool) then file
    else {
      val action: Option[(Double, String)] = tool match {
        case "convert" if ext != "csv" => Some(ext match {
          case "docx" => (0.22, "txt")
          case "raw" => (0.42, "png")
          case "tiff" => (0.52, "png")
          case "psd" => (0.14, "png")
          case _ => (1.0, ext)
        })
        case "lossless" => ext match {
          case "txt" | "csv" => Some((0.34, ext))
          case "docx" => Some((0.86, ext))
          case "mp4" => Some((0.96, ext))
          case "raw" => Some((0.42, "png"))
          case "tiff" => Some((0.52, "png"))
          case _ => None
        }
        case "lossy" => ext match {
          case "mp4" => Some((0.11, ext))
          case "raw" | "tiff" => Some((0.09, "jpg"))
          case "psd" => Some((0.05, "jpg"))
          case _ => None
        }
        case _ => None
      }
      action.fold(file) { (factor, nextExt) =>
        val metadata = if tool == "convert" then Nil
        else if tool == "lossless" && List("raw", "tiff").contains(ext) && !file.metadata.exists(_.startsWith("Auflösung:")) then
          file.metadata :+ (if ext == "raw" then "Auflösung: 4032×3024" else "Auflösung: 4960×7016")
        else file.metadata
        file.copy(name = if nextExt == ext then file.name else file.name.replaceFirst("\\.[^.]+$", s".$nextExt"),
          bytes = math.max(1L, math.round(file.bytes * factor)), metadata = metadata, applied = (file.applied :+ tool).sortBy(tools.indexOf))
      }
    }
  }
}

/** A native live comparison resolves the referenced interaction in the loaded workbook. */
@key("PreviousAnswer")
case class PreviousAnswer(referenceId: ElementId) extends CompressionExperiment derives ReadWriter
