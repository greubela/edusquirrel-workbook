package it.evadid.workbook.content.wip

import it.evadid.workbook.interactions.ItemFeedback
import it.evadid.workbook.elements.WorkbookContent
import it.evadid.workbook.abstractions.WorkbookId

import it.evadid.core.datastructures.language.LanguageConfig

import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.session.user.User
import it.evadid.workbook.content.WorkbookFactory
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}
import it.evadid.workbook.elements.display.{CollapsibleInstructionElement, ColumnPanel}
import it.evadid.workbook.elements.display.LabeledWorkbookElement.HintLabel
import it.evadid.workbook.interactions.compression.CompressionExperimentInteraction
import it.evadid.workbook.interactions.slideshow.*
import it.evadid.workbook.elements.structure.Workbook
import it.evadid.workbook.interactions.compression.*
import it.evadid.workbook.interactions.choice.WorkbookContentChoiceInteraction
import it.evadid.workbook.elements.structure.ExerciseContainer
import it.evadid.workbook.elements.structure.WorkbookSection
import it.evadid.workbook.elements.display.ContentDisplay
import it.evadid.workbook.interactions.assignment.AssignmentInteraction
import it.evadid.workbook.interactions.assignment.AssignmentItem
import it.evadid.workbook.elements.display.LabeledWorkbookElement
import it.evadid.workbook.abstractions.WorkbookContentLabel

/** Native reconstruction of every chapter and activity in the retained standalone workbook. */
case class CreateCompressionWorkbook() extends WorkbookFactory {
  override val languages: LanguageConfig = LanguageConfig(List(German, English, Danish))
  override val workbookId = WorkbookId("CompressionWorkbook")

  private val key = WorkbookContentLabel.CompressionWorkbook


  /** Files to sort into `fields`, each by its label, expected field, wrong feedback, reason prompt and explanation. */
  private def sortingWithReasons(elementId: ElementId, fields: Seq[LanguageMapContentId],
      items: Seq[(LanguageMapContentId, Int, LanguageMapContentId, LanguageMapContentId, Option[LanguageMapContentId])],
      immediateFeedback: Boolean): AssignmentInteraction =
    AssignmentInteraction.sortingWithReason(elementId, fields.map(WorkbookContent(_)),
      items.map((label, field, wrong, reasonPrompt, explanation) =>
        AssignmentItem(WorkbookContent(label), ItemFeedback(Some(wrong), explanation), Some(reasonPrompt)) -> field), immediateFeedback)

  private def experiment(elementId: ElementId, title: String, initial: CompressionExperiment,
      challenges: Seq[CompressionChallenge] = Nil): WorkbookElement =
    CompressionExperimentInteraction(elementId, CompressionText.source(title), initial, challenges)

  private def activity(widget: String): WorkbookElement = widget match {
    case "calculator-video" => experiment(ElementId(widget), "section0.task1.title", VideoBudget())
    case "calculator-photo" => experiment(ElementId(widget), "section0.task2.title", PhotoBudget())
    case "widget-s1-rle" => experiment(ElementId(widget), "lossless.task2.title", RunLengthText(),
      List(CompressionChallenge.RunLengthSave50, CompressionChallenge.RunLengthNegativeSaving, CompressionChallenge.RunLengthLongRun))
    case "widget-s1-rle-text" => experiment(ElementId(widget), "lossless.task3.title", RunLengthText(CreateCompressionWorkbook.sampleText))
    case "widget-s1-dict" => experiment(ElementId(widget), "widget.dict.dictTableLabel", DictionaryText(CreateCompressionWorkbook.sampleText))
    case "widget-s1-efficiency" => sortingWithReasons(ElementId(widget),
      List("optionRle", "optionDict", "optionNone").map(k => CompressionText.source(s"widget.efficiency.$k")),
      List(1, 2, 1, 0).zipWithIndex.map((correct, i) => (CompressionText.source(s"widget.efficiency.files.${i}.nativeLabel"), correct,
        CompressionText.source(s"widget.efficiency.files.${i}.feedbackWrong"), CompressionText.source("widget.efficiency.reasonPrompt"),
        Some(CompressionText.source(s"widget.efficiency.files.${i}.feedbackCorrect")))), immediateFeedback = false)
    case "widget-s2-bitflip" => experiment(ElementId(widget), "lossy.task1.title", BitComparison())
    case "widget-s2-jpeg-slideshow" => Slideshow(ElementId(widget),
      (0 until 6).map(i => ContentDisplay.text(ElementId(s"jpeg-image-$i"), key(s"jpegImage$i"))).toList)
    case "widget-s2-blockavg" => experiment(ElementId(widget), "lossy.task3.title", ImageBlocks(CreateCompressionWorkbook.imageResource),
      List(CompressionChallenge.ImageSmallFile, CompressionChallenge.ImageFaceDetails, CompressionChallenge.ImageEyeColour))
    case "widget-s2-blocksize" => experiment(ElementId(widget), "lossy.task4.title", ImageBlocks(CreateCompressionWorkbook.imageResource, separateChannels = false))
    case "widget-s2-text-vs-jpeg" => experiment(ElementId(widget), "lossy.task5.title", ImageBlocks(CreateCompressionWorkbook.screenshotResource,
      imageWidth = CompressionSourceData.screenshotWidth, imageHeight = CompressionSourceData.screenshotHeight, comparison = Some(ImageFileComparison(
        CompressionSourceData.screenshotTextBytes, CompressionSourceData.screenshotBytes))))
    case "widget-s2-lossy-closing" => sortingWithReasons(ElementId(widget),
      List("optionLossy", "optionLossless", "optionNone").map(k => CompressionText.source(s"widget.lossyClosing.$k")),
      List(0, 0, 1, 2).zipWithIndex.map((correct, i) => (CompressionText.source(s"widget.lossyClosing.files.${i}.nativeLabel"), correct,
        CompressionText.source(s"widget.lossyClosing.files.${i}.feedbackWrong"), CompressionText.source("widget.lossyClosing.reasonPrompt"),
        Some(CompressionText.source(s"widget.lossyClosing.files.${i}.feedbackCorrect")))), immediateFeedback = false)
    case "widget-s3-fileinspector" => experiment(ElementId(widget), "filetypes.task1.title", FileInspection(CompressionSourceData.inspectorText, formattedContent = Some(key("inspectorFormattedLetter"))))
    case "widget-s3-zip" => experiment(ElementId(widget), "filetypes.task4.title", TransferSimulation(CompressionSourceData.archiveFiles))
    case "widget-s4-filesystem" => experiment(ElementId(widget), "final.task1.title", FileOverview(CompressionSourceData.scenarios.filterNot(_.tutorial)))
    case key if key.startsWith("widget-s4-sim-") =>
      val scenario = key.stripPrefix("widget-s4-sim-")
      experiment(ElementId(widget), s"widget.filesystemSimulator.scenarios.$scenario", CompressionSourceData.scenarios.find(_.scenario == scenario).get)
    case key => throw IllegalArgumentException(s"Unmapped compression activity: $key")
  }

  /** A text is named by its block and its dotted key: some texts, such as a challenge's title, recur
    * in several blocks. */
  private def element(block: CompressionSourceContent.Block, n: CompressionSourceContent.Node): WorkbookElement = n.kind match {
    case "text" => ContentDisplay.text(ElementId(s"${nameFromKey(block.title)}-${nameFromKey(n.value)}"), CompressionText.source(n.value))
    // `value` names the answer's code skeleton, `extra` its hint cards (`key|...`).
    case "answer" => CompressionExperimentInteraction(ElementId(n.id), CompressionText.source("common.answerPlaceholder"), WrittenAnswer(
      if n.value.isEmpty then "" else CompressionSourceData.skeletons(n.value), n.value.nonEmpty), hintCards = n.extra.split('|').toList.filter(_.nonEmpty).map(CompressionText.source))
    case "widget" => activity(n.id)
    case "materials" => ContentDisplay.text(ElementId(n.id), key(n.value))
    case "details" => CollapsibleInstructionElement(ElementId(n.id), CompressionText.source(n.value), CompressionText.source(n.extra), initiallyCollapsed = false)
    case "ethics" => experiment(ElementId(n.id), "intro.ethicsQuestion", EthicalReflection())
    case "choice" => WorkbookContentChoiceInteraction.of(ElementId(n.id), CompressionText.source(n.value), n.extra.split('|').toList.map(CompressionText.source))
    case "columns" =>
      // `value` names each column's text and its heading (`text:heading`), `extra` the labels of the arrows between them.
      val columns = n.value.split('|').toList.map(_.split(':').toList).map {
        case List(name, heading) => LabeledWorkbookElement.text(ElementId(s"${n.id}-${nameFromKey(name)}"), key(heading), CompressionText.source(name), HintLabel)
        case malformed => throw IllegalArgumentException(s"Column of ${n.id} is not `text:heading`: ${malformed.mkString(":")}")
      }
      ColumnPanel(ElementId(n.id), columns,
        n.extra.split('|').toList.zipWithIndex.collect { case (label, index) if label.nonEmpty => index -> key(label) }.toMap)
    case "compare" => experiment(ElementId(n.id), "final.task1.b.thenLabel", PreviousAnswer(ElementId("answer-intro")))
    case key => throw IllegalArgumentException(s"Unmapped source node: $key")
  }

  /** A section's blocks by task: the untitled blocks (openers and bridging texts) lead into the task after them, those
    * at the end of a section close the task before them, and a section without tasks is one box under its own title. */
  private def tasks(s: CompressionSourceContent.Section): Seq[(String, Seq[CompressionSourceContent.Block])] = {
    val (groups, pending) = s.blocks.foldLeft((Vector.empty[(String, Seq[CompressionSourceContent.Block])], Vector.empty[CompressionSourceContent.Block])) {
      case ((groups, pending), b) if b.title == s.title => (groups, pending :+ b)
      case ((groups, pending), b) => (groups :+ (b.title -> (pending :+ b)), Vector.empty)
    }
    if pending.isEmpty then groups
    else groups.lastOption.fold(Vector(s.title -> pending)) { case (title, blocks) => groups.init :+ (title -> (blocks ++ pending)) }
  }

  override lazy val createWorkbook: Workbook = workbook(key("workbookTitle"), CompressionSourceContent.sections.map { s =>
    WorkbookSection.titled(ElementId(s.id), CompressionText.source(s.title), tasks(s).map { (title, blocks) =>
      ExerciseContainer(ElementId(nameFromKey(title)), CompressionText.source(title), blocks.flatMap { b =>
        b.nodes.filterNot(n => n.kind == "text" && n.value == b.title).map(element(b, _))
      })
    })
  }, User.YanneckDimitrov)
}

object CreateCompressionWorkbook {
  val sampleText = CompressionSourceData.sampleText
  val imageResource = "workbookresources/compression/source-cat.jpg"
  val screenshotResource = "workbookresources/compression/Material/Sektion 2/Screenshot.png"
}
