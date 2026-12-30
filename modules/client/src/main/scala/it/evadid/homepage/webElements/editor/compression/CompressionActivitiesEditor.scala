package it.evadid.homepage.webElements.editor.compression

import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.workbook.abstractions.WorkbookContentLabel.CompressionWorkbook
import it.evadid.workbook.content.wip.CreateCompressionWorkbook
import it.evadid.workbook.control.InteractionSignals.*

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.{ButtonState, HtmlButtonElement, LabelSelection, Playback}
import it.evadid.workbook.sync.UpdateImportance.MAJOR
import it.evadid.workbook.interactions.compression.*
import org.scalajs.dom
import com.raquo.laminar.DomApi
import it.evadid.workbook.interactions.compression.CompressionExperimentInteraction
import scala.scalajs.js.Dynamic
import it.evadid.homepage.workbook.htmlRenderer.displayRenderer.WorkbookContentView
import scala.concurrent.duration.DurationInt

/** Native Laminar controls for the activities that accompany the compression models. */
case class CompressionActivitiesEditor(fullInfo: FullInfo, answer: Var[CompressionExperiment], initial: CompressionExperiment) extends Editor[CompressionExperiment] {


  private def action(key: String)(run: => Unit): Element =
    HtmlButtonElement.withLabel(fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey(key))), _ => run, Val(ButtonState())).getDomElement()

  /** As in the original edition: steps of 1024, named GB, MB and KB. */
  private def size(bytes: Long): String = if bytes >= 1024L * 1024 * 1024 then f"${bytes.toDouble / (1024L * 1024 * 1024)}%.1f GB"
  else if bytes >= 1024 * 1024 then f"${bytes.toDouble / (1024 * 1024)}%.1f MB" else if bytes >= 1024 then f"${bytes.toDouble / 1024}%.1f KB" else s"$bytes Bytes"

  private def formattedDocument(v: FileInspection): Element = v.formattedContent match {
    case None => pre(cls := "compression-output", v.text)
    case Some(id) => div(child <-- fullInfo.signals.textSignal(id).map { content =>
      foreignHtmlElement(DomApi.unsafeParseHtmlString(s"<div>$content</div>"))
    })
  }

  /** The storage map of `v`: one area per file, proportional to its size and coloured by its kind, with the legend of
    * the kinds it shows; clicking an area applies the chosen tool where `editable`. */
  /** Records that the learner looked at a file's details, the tutorial's first step. */
  private def markHovered(): Unit =
    if !answer.now().asInstanceOf[FileSimulation].hovered then answer.update(a => a.asInstanceOf[FileSimulation].copy(hovered = true))

  def treemap(v: FileSimulation, editable: Boolean): Element = {
    val widths = CompressionSimulation.mapShares(v.files).map(_ * 1000)
    val blocks = v.files.zip(widths.scanLeft(0.0)(_ + _)).zipWithIndex.map { case ((f, left), i) =>
      svg.g(svg.titleTag(s"${f.name}: ${size(f.bytes)}; ${f.metadata.mkString("; ")}"),
        svg.rect(svg.x := left.toString, svg.y := "0", svg.width := widths(i).toString, svg.height := "120", svg.cls := s"compression-area compression-kind-${f.kind}"),
        onMouseOver --> (_ => if editable then markHovered()),
        onClick --> (_ => if editable then answer.update(a => a.asInstanceOf[FileSimulation].click(i))))
    }
    div(
      div(role := "img", aria.label <-- fullInfo.signals.textSignal(CompressionWorkbook("storageMap")), svg.svg(svg.viewBox := "0 0 1000 120", svg.cls := "compression-treemap", blocks)),
      ul(cls := "compression-legend", v.files.map(_.kind).distinct.map(kind =>
        li(cls := s"compression-kind-$kind", text <-- fullInfo.signals.textSignal(CompressionWorkbook(s"fileKind${kind.capitalize}"))))))
  }

  private def fileView(v: FileSimulation, editable: Boolean): Element =
    div(
      p(cls := "compression-summary", span(text <-- fullInfo.signals.textSignal(CompressionWorkbook("fileSummary"), Seq(size(v.bytes), v.fileCount.toString, v.steps.toString))),
        span(text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey(if v.hasProblematicMetadata then "widget.filesystemSimulator.metadataYes" else "widget.filesystemSimulator.metadataNo")))),
        v.change.fold[Element](span())(change => span(role := "status", cls := "compression-change", change match {
          case FileChange(saved, _) if saved > 0 => s" · −${size(saved)}"
          case FileChange(saved, _) if saved < 0 => s" · +${size(-saved)}"
          case FileChange(_, removed) => span(" · ", text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey(
            if removed then "widget.filesystemSimulator.deltaMetaOnly" else "widget.filesystemSimulator.deltaUnchanged"))))
        }))),
      treemap(v, editable),
      detailsTag(onMountCallback(ctx => ctx.thisNode.ref.asInstanceOf[Dynamic].open = fileTableOpen.now()),
        onToggle --> (event => fileTableOpen.set(event.target.asInstanceOf[Dynamic].open.asInstanceOf[Boolean])),
        summaryTag(text <-- fullInfo.signals.textSignal(CompressionWorkbook("fileTableToggle"))), div(cls := "compression-table-wrap", table(thead(tr(List("storageName", "fileBytes", "fileMetadata").map(key => th(text <-- fullInfo.signals.textSignal(CompressionWorkbook(key)))))),
        tbody(v.files.zipWithIndex.map { (f, i) =>
          tr(
            td(if editable then button(typ := "button",
              cls := (if v.selected.contains(i) then "compression-file-selected" else ""), aria.pressed := v.selected.contains(i).toString,
              title := f.metadata.mkString("; "), f.name,
              onMouseOver --> (_ => markHovered()), onFocus --> (_ => markHovered()),
              onClick --> (_ => answer.update(a => a.asInstanceOf[FileSimulation].click(i)))) else span(f.name)),
            td(size(f.bytes), if f.count > 1 then span(text <-- fullInfo.signals.textSignal(CompressionWorkbook("groupFileCount"), Seq(f.count.toString))) else span()),
            td(cls := (if f.problematic then "compression-error" else ""), f.metadata.mkString("; "), s" [${f.kind}]"))
        })))),
      if v.error then p(role := "alert", cls := "compression-error", text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey("widget.filesystemSimulator.archiveMetadataError")))) else span(),
      if v.complete then p(role := "status", cls := "compression-success", text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey("widget.filesystemSimulator.success")), Seq(v.steps.toString))) else span())

  override def getDomElement(): Element = {
    val content: Element = initial match {
      case v: WrittenAnswer => textArea(cls := (if v.code then "compression-written-answer compression-code" else "compression-written-answer"),
        aria.label <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey("common.answerPlaceholder"))),
        controlled(value <-- answer.signal.map(_.asInstanceOf[WrittenAnswer].text), onInput.mapToValue --> (text => answer.update(a => a.asInstanceOf[WrittenAnswer].copy(text = text)))),
        onKeyDown --> (event => if v.code && event.key == "Tab" then {
          event.preventDefault();
          val target = event.target.asInstanceOf[dom.HTMLTextAreaElement]
          val start = target.selectionStart;
          val end = target.selectionEnd
          val current = answer.now().asInstanceOf[WrittenAnswer]
          answer.set(current.copy(text = current.text.take(start) + "  " + current.text.drop(end)))
          target.setSelectionRange(start + 2, start + 2)
        }))
      case _: EthicalReflection => div(
        List("Yes", "No", "Maybe").zipWithIndex.map((key, i) => label(input(typ := "radio", nameAttr := "compression-ethics",
          checked <-- answer.signal.map(_.asInstanceOf[EthicalReflection].selected.contains(i)),
          onChange.mapToChecked --> (selected => if selected then answer.update(a => a.asInstanceOf[EthicalReflection].copy(selected = Some(i))))), span(text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey(s"intro.ethics$key")))))),
        child <-- answer.signal.map(_.asInstanceOf[EthicalReflection].selected).distinct.map { selected =>
          selected.fold[Element](span()) { i =>
            label(span(text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey(s"intro.ethicsFollowup${List("Yes", "No", "Maybe")(i)}")))),
              textArea(controlled(value <-- answer.signal.map(_.asInstanceOf[EthicalReflection].reason),
                onInput.mapToValue --> (text => answer.update(a => a.asInstanceOf[EthicalReflection].copy(reason = text))))))
          }
        })
      case _: BitComparison => div(
        h3(text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey("widget.bitflip.passwordLabel")))),
        pre(text <-- answer.signal.map(a => a.asInstanceOf[BitComparison].password.bytes.map(b => String.format("%8s", Integer.toBinaryString(b)).replace(' ', '0')).mkString(" "))),
        p(text <-- answer.signal.map(_.asInstanceOf[BitComparison].password.changed)),
        action("widget.bitflip.flipButton") {
          answer.update { a =>
            val v = a.asInstanceOf[BitComparison]
            val bit = List(47, 12, 83, 31, 96)(v.passwordFlips % 5) % (v.password.original.length * 8)
            v.copy(password = v.password.copy(flippedBit = Some(bit)), passwordFlips = v.passwordFlips + 1)
          }
        },
        h3(text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey("widget.bitflip.imageLabel")))), p(text <-- fullInfo.signals.textSignal(CompressionWorkbook("pixelNote"))),
        canvasTag(width := "128", height := "128", cls := "compression-bit-image", aria.label <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey("widget.bitflip.imageLabel"))),
          onMountCallback(ctx => {
            ctx.thisNode.ref.width = 128;
            ctx.thisNode.ref.height = 128
            answer.signal.foreach { a =>
              val v = a.asInstanceOf[BitComparison];
              val c = ctx.thisNode.ref.getContext("2d").asInstanceOf[dom.CanvasRenderingContext2D]
              val data = c.createImageData(128, 128)
              for i <- 0 until 16384 do {
                val d = math.hypot(i % 128 - 64, i / 128 - 64);
                val on = (d >= 48 && d <= 56) != v.imageBit.contains(i)
                val gray = if on then 0 else 255
                data.data(i * 4) = gray; data.data(i * 4 + 1) = gray; data.data(i * 4 + 2) = gray; data.data(i * 4 + 3) = 255
              };
              c.putImageData(data, 0, 0)
            }(using ctx.owner)
          })),
        p(text <-- LabelSelection.formatted(answer.signal, Seq("bitsUnchanged", "bitChangedAt"), (key => fullInfo.signals.textSignal(CompressionWorkbook(key))))(a =>
          Some(a.asInstanceOf[BitComparison].imageBit.fold("bitsUnchanged" -> Nil)(i => "bitChangedAt" -> Seq(i.toString))))),
        action("widget.bitflip.flipButton") {
          answer.update { a =>
            val v = a.asInstanceOf[BitComparison]
            v.copy(imageBit = Some(List(8192, 1337, 12000, 2048, 10000)(v.imageFlips % 5)), imageFlips = v.imageFlips + 1)
          }
        })
      case v: FileInspection => div(
        p(text <-- fullInfo.signals.textSignal(CompressionWorkbook("inspectorNote"), Seq(CompressionAlgorithms.utf8Bytes(v.text).toString, v.docxModelBytes.toString))),
        h3(text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey("widget.fileInspector.visualLabel")))),
        div(cls := "compression-controls", div(h3("bericht.txt"), pre(cls := "compression-output", v.text)),
          div(h3("bericht.docx"), formattedDocument(v))),
        h3(text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey("widget.fileInspector.structureLabel")))),
        List("[Content_Types].xml" -> "contentTypesDesc", "_rels/.rels" -> "relsDesc", "docProps/core.xml" -> "coreDesc",
          "docProps/app.xml" -> "appDesc", "word/document.xml" -> "documentDesc", "word/styles.xml" -> "stylesDesc").map { (file, key) =>
          detailsTag(onMountCallback(ctx => answer.signal.foreach(v => ctx.thisNode.ref.asInstanceOf[Dynamic].open = v.asInstanceOf[FileInspection].expanded.contains(file))(using ctx.owner)), summaryTag(file), p(text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey(s"widget.fileInspector.$key")))),
            onToggle --> (event => {
              val opened = event.target.asInstanceOf[Dynamic].open.asInstanceOf[Boolean]
              answer.update { a =>
                val v = a.asInstanceOf[FileInspection]
                v.copy(expanded = if opened then (v.expanded :+ file).distinct else v.expanded.filterNot(_ == file))
              }
            }))
        })
      case v: TransferSimulation => div(
        p(text <-- fullInfo.signals.textSignal(CompressionWorkbook("transferNote"))),
        p(text <-- fullInfo.signals.textSignal(CompressionWorkbook("transferSummary"), Seq(v.files.size.toString, v.payload.toString, (v.payload + 320).toString))),
        child <-- answer.signal.map { a =>
          val state = a.asInstanceOf[TransferSimulation]
          div(state.files.zipWithIndex.map((file, i) => p(file._1, " · ",
            span(text <-- fullInfo.signals.textSignal(CompressionWorkbook(if state.step >= (i + 1) * 4 then "transferDone" else if state.step < i * 4 then "transferReady" else List("transferAllocate", "transferOpen", "transferCopy", "transferClose")(state.step % 4)))))),
            p("beweise.zip · ", span(text <-- fullInfo.signals.textSignal(CompressionWorkbook(if state.step >= 20 then "transferDone" else if state.step == 0 then "transferReady" else List("transferAllocate", "transferOpen", "transferCopy", "transferClose")(math.min(3, state.step / 5)))))))
        },
        action("widget.zipArchive.simulateButton") {
          answer.update(a => a.asInstanceOf[TransferSimulation].copy(step = 0));
          transfer.play()
        },
        button(typ := "button", text <-- fullInfo.signals.textSignal(CompressionWorkbook("nextStep")), onClick --> (_ => answer.update(a => transferStep(a.asInstanceOf[TransferSimulation])))),
        transfer.binder,
        v.files.map((file, content) => detailsTag(summaryTag(file), pre(cls := "compression-output", content))),
        (0 until 4).map(i => detailsTag(summaryTag(text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey(s"widget.zipArchive.faq.$i.q")))),
          // The first answer names the sizes; the others are authored text, the second with a glossary term.
          if i == 0 then p(text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey(s"widget.zipArchive.faq.$i.a")),
            Seq(s"${v.payload} / ${v.payload + 320} Bytes")))
          else p(child <-- fullInfo.signals.contentSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey(s"widget.zipArchive.faq.$i.a"))).map(WorkbookContentView.inlineText)))))
      case _: FileSimulation => div(
        div(cls := "compression-controls", CompressionSimulation.tools.map { tool =>
          button(typ := "button",
            text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey(s"widget.filesystemSimulator.tools.$tool.label"))),
            aria.pressed <-- answer.signal.map(_.asInstanceOf[FileSimulation].tool == tool).map(_.toString),
            onClick --> (_ => answer.update(a => a.asInstanceOf[FileSimulation].choose(tool))))
        }),
        p(text <-- LabelSelection(answer.signal, "widget.filesystemSimulator.noToolHint" +: CompressionSimulation.tools.map(tool =>
          s"widget.filesystemSimulator.tools.$tool.hint"), key => fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey(key))))(a => {
          val v = a.asInstanceOf[FileSimulation]
          Some(if v.tool.isEmpty then "widget.filesystemSimulator.noToolHint" else s"widget.filesystemSimulator.tools.${v.tool}.hint")
        })),
        if initial.asInstanceOf[FileSimulation].tutorial then div(h3(text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey("widget.filesystemSimulator.tutorialTitle")))),
          p(text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey("widget.filesystemSimulator.tutorialIntro")))),
          child <-- answer.signal.map { a =>
            val v = a.asInstanceOf[FileSimulation]
            ul(List("hover" -> v.hovered, "tool" -> v.chosenTool, "click" -> v.clickedFile, "status" -> v.complete).map((key, done) =>
              li(if done then "✓ " else "○ ", text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey(s"widget.filesystemSimulator.tutorialSteps.$key"))))))
          }) else span(),
        button(typ := "button", text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey("widget.filesystemSimulator.archiveCreate"))),
          disabled <-- answer.signal.map(a => a.asInstanceOf[FileSimulation].selected.size < 2),
          onClick --> (_ => answer.update(a => a.asInstanceOf[FileSimulation].archive))),
        child <-- answer.signal.map(a => fileView(a.asInstanceOf[FileSimulation], true)))
      case v: FileOverview => div(
        label(span(text <-- fullInfo.signals.textSignal(CompressionWorkbook("storageScenario"))), select(
          value <-- answer.signal.map(_.asInstanceOf[FileOverview].selected.toString),
          v.scenarios.zipWithIndex.map((s, i) => option(value := i.toString, text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey(s"widget.filesystemSimulator.scenarios.${s.scenario}"))))),
          onChange.mapToValue --> (value => answer.update(a => a.asInstanceOf[FileOverview].copy(selected = value.toInt))))),
        child <-- answer.signal.map(a => {
          val v = a.asInstanceOf[FileOverview];
          fileView(v.scenarios(v.selected), false)
        }),
        h3(text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey("widget.filesystem.fileTypesOverview.title")))),
        CompressionSimulation.fileTypeExtensions.zipWithIndex.map((extension, i) => detailsTag(summaryTag(code(extension), " ",
          span(text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey(s"widget.filesystem.fileTypesOverview.items.$i.label"))))),
          p(text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey(s"widget.filesystem.fileTypesOverview.items.$i.text")))))))
      case v: PreviousAnswer =>
        fullInfo.current.allAvailableInteractions.collectFirst { case e: CompressionExperimentInteraction if e.elementId == v.referenceId => e } match {
          case Some(e) =>
            val state = fullInfo.interactions.boundVar(e, MAJOR)
            blockQuote(text <-- fullInfo.signals.textSignal(CompressionWorkbook("comparisonEmpty")).combineWith(state.signal).map((empty, a) => {
              val text = a.asInstanceOf[WrittenAnswer].text;
              if text.isEmpty then empty else text
            }))
          case None => p(text <-- fullInfo.signals.textSignal(CompressionWorkbook("comparisonEmpty")))
        }
      case _ => span()
    };
    div(content)
  }

  def stop(): Unit = transfer.pause()

  /** One step of the transfer: four per file, up to the last. */
  private def transferStep(v: TransferSimulation): TransferSimulation = v.copy(step = math.min(v.files.size * 4, v.step + 1))

  /** Plays the transfer automatically, a step every 250 ms, up to the last. */
  /** Whether the file table of the storage scenarios is open; kept here because the view is rebuilt on every change. */
  private val fileTableOpen = Var(false)

  private val transfer = Playback[CompressionExperiment](answer.signal, Val(250.millis), a => {
    val next = transferStep(a.asInstanceOf[TransferSimulation])
    answer.set(next)
    next.step < next.files.size * 4
  })
}
