package it.evadid.homepage.webElements.editor.compression

import it.evadid.workbook.abstractions.WorkbookContentLabel.CompressionWorkbook
import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.workbook.interactions.compression.*

object CompressionExperimentView {
  private val summaryKeys = Seq("photoSummary", "videoSummary", "rleSummary", "dictionarySummary", "bitsSummary", "imageSummary",
    "archiveSummary", "storageSummary", "simulationSummary")

  def summary(fullInfo: FullInfo, value: Signal[CompressionExperiment]): Signal[String] = LabelSelection.formatted(value, summaryKeys, (key => fullInfo.signals.textSignal(CompressionWorkbook(key))))(summaryMessage)

  private def summaryMessage(value: CompressionExperiment): Option[(String, Seq[String])] = {
    val (key, fields) = value match {
      case v: PhotoBudget => ("photoSummary", Seq(v.capacityMB.toString, v.count.toString, v.photoMB.toString))
      case v: VideoBudget => ("videoSummary", Seq(f"${v.megabytes}%.2f", v.capacityMB.toString))
      case v: RunLengthText => ("rleSummary", Seq(CompressionAlgorithms.utf8Bytes(v.text).toString, CompressionAlgorithms.runBytes(CompressionAlgorithms.runs(v.text)).toString))
      case v: DictionaryText => ("dictionarySummary", Seq(v.step.toString, CompressionAlgorithms.wordCount(v.text).toString))
      case v: TextBits => ("bitsSummary", Seq(v.original, v.changed.map(c => if c.isControl then '\uFFFD' else c).mkString))
      case v: ImageBlocks => ("imageSummary", Seq(v.luminanceBlock.toString, v.luminanceBlock.toString, v.chromaBlock.toString, v.chromaBlock.toString, v.sampleBytes.toString))
      case v: ArchiveBudget => ("archiveSummary", Seq(v.payloadBytes.toString, f"${v.individualSeconds}%.2f", v.archiveBytes.toString, f"${v.archiveSeconds}%.2f"))
      case v: StorageStudy => ("storageSummary", Seq(v.current.megabytes.toString, v.capacityMB.toString, math.max(0L, v.current.megabytes - v.capacityMB).toString))
      case v: FileSimulation => ("simulationSummary", Seq(f"${v.bytes.toDouble / (1024 * 1024)}%.2f", "16384", f"${math.max(0L, v.bytes - CompressionSimulation.capacity).toDouble / (1024 * 1024)}%.2f"))
      case _ => ("", Seq.empty[String])
    }
    Option.when(key.nonEmpty)(key -> fields)
  }
}
