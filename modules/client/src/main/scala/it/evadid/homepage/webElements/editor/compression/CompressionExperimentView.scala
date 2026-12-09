package it.evadid.homepage.webElements.editor.compression

import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.homepage.workbook.htmlRenderer.LaminarRenderHelper
import it.evadid.workbook.interactions.compression.*

object CompressionExperimentView {
  /** The language-map key of a text of the original edition, named by its dotted path there:
    * `widget.rle.challenges.save50` is `sourceWidgetRleChallengesSave50` (as `sync-compression-source.mjs` writes it). */
  def sourceKey(path: String): String = "source" + path.split('.').map(_.capitalize).mkString
  def localized(fullInfo: FullInfo, key: String): Signal[String] = fullInfo.signals.textSignal(LanguageMapContentId(s"compressionWorkbook/$key"))
  def format(fullInfo: FullInfo, key: String, fields: (String, String)*): Signal[String] = localized(fullInfo, key).map(LabelSelection.fill(_, fields))

  private val summaryKeys = Seq("photoSummary", "videoSummary", "rleSummary", "dictionarySummary", "bitsSummary", "imageSummary",
    "archiveSummary", "storageSummary", "simulationSummary")

  def summary(fullInfo: FullInfo, value: Signal[CompressionExperiment]): Signal[String] = LabelSelection.formatted(value, summaryKeys, localized(fullInfo, _))(summaryMessage)

  private def summaryMessage(value: CompressionExperiment): Option[(String, Seq[(String, String)])] = {
    val (key, fields) = value match {
      case v: PhotoBudget => ("photoSummary",Map("count" -> v.count.toString,"size" -> v.photoMB.toString,"capacity" -> v.capacityMB.toString))
      case v: VideoBudget => ("videoSummary", Map("size" -> f"${v.megabytes}%.2f", "capacity" -> v.capacityMB.toString))
      case v: RunLengthText => ("rleSummary", Map("original" -> CompressionAlgorithms.utf8Bytes(v.text).toString,
        "encoded" -> CompressionAlgorithms.runBytes(CompressionAlgorithms.runs(v.text)).toString))
      case v: DictionaryText => ("dictionarySummary", Map("step" -> v.step.toString, "total" -> CompressionAlgorithms.wordCount(v.text).toString))
      case v: TextBits => ("bitsSummary", Map("original" -> v.original, "changed" -> v.changed.map(c => if c.isControl then '\uFFFD' else c).mkString))
      case v: ImageBlocks => ("imageSummary", Map("y" -> v.luminanceBlock.toString, "c" -> v.chromaBlock.toString,
        "size" -> v.sampleBytes.toString))
      case v: ArchiveBudget => ("archiveSummary", Map("individual" -> f"${v.individualSeconds}%.2f", "archive" -> f"${v.archiveSeconds}%.2f",
        "payload" -> v.payloadBytes.toString, "size" -> v.archiveBytes.toString))
      case v: StorageStudy => ("storageSummary", Map("size" -> v.current.megabytes.toString, "capacity" -> v.capacityMB.toString,
        "missing" -> math.max(0L, v.current.megabytes - v.capacityMB).toString))
      case v: FileSimulation => ("simulationSummary", Map("size" -> f"${v.bytes.toDouble / (1024*1024)}%.2f", "capacity" -> "16384", "missing" -> f"${math.max(0L,v.bytes-CompressionSimulation.capacity).toDouble / (1024*1024)}%.2f"))
      case _ => ("", Map.empty[String,String])
    }
    Option.when(key.nonEmpty)(key -> fields.toSeq)
  }
}
