package it.evadid.homepage.webElements.editor.compression

import it.evadid.workbook.abstractions.WorkbookContentLabel.CompressionWorkbook
import it.evadid.workbook.content.wip.CreateCompressionWorkbook
import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.workbook.interactions.compression.*

/** Edits the renderer's bound value; invalid numeric drafts never replace saved settings. */
case class CompressionEditor(fullInfo: FullInfo, answer: Var[CompressionExperiment], initial: CompressionExperiment, locked: Signal[Boolean])
  extends HtmlAppElement {

  import CompressionExperimentView.summary

  private lazy val activities = CompressionActivitiesEditor(fullInfo, answer, initial, locked)
  private val resetDrafts = new EventBus[Unit]

  private def numberControl(key: String, get: CompressionExperiment => Double, set: (CompressionExperiment, Double) => CompressionExperiment,
      min: Double, max: Double, integer: Boolean = true): Element = {
    def show(value: Double): String = if integer then value.toLong.toString else value.toString

    val draft = Var(show(get(answer.now())))
    val invalid = Var(false)

    def parsed(text: String): Option[Double] =
      text.toDoubleOption.filter(v => v.isFinite && v >= min && v <= max && (!integer || v == math.floor(v)))

    label(cls := "compression-control", span(text <-- fullInfo.signals.textSignal(CompressionWorkbook(key))),
      input(typ := "number", minAttr := min.toString, maxAttr := max.toString, stepAttr := (if integer then "1" else "any"),
        disabled <-- locked, aria.invalid <-- invalid.signal.map(_.toString),
        // A draft that already reads as the saved value is kept (e.g. "0.50"); other values replace it.
        onMountCallback(ctx => answer.signal.changes.foreach(value => {
          val next = get(value)
          if !parsed(draft.now()).contains(next) then {
            draft.set(show(next));
            invalid.set(false)
          }
        })(using ctx.owner)),
        onMountCallback(ctx => resetDrafts.events.foreach(_ => {
          draft.set(show(get(answer.now())));
          invalid.set(false)
        })(using ctx.owner)),
        value <-- draft.signal, onInput.mapToValue --> (value => {
          draft.set(value)
          val valid = parsed(value)
          invalid.set(valid.isEmpty)
          valid.foreach(v => answer.update(a => set(a, v)))
        })),
      child <-- invalid.signal.map(bad => if bad then span(cls := "compression-error", text <-- fullInfo.signals.textSignal(CompressionWorkbook("invalidNumber"))) else span()))
  }

  private def textControl(get: CompressionExperiment => String, set: (CompressionExperiment, String) => CompressionExperiment): Element =
    label(cls := "compression-control", span(text <-- fullInfo.signals.textSignal(CompressionWorkbook("experimentText"))),
      textArea(maxLength := 2000, disabled <-- locked,
        controlled(value <-- answer.signal.map(get), onInput.mapToValue --> (value => answer.update(a => set(a, value))))))

  private def blockControl(key: String, get: CompressionExperiment => Int, set: (CompressionExperiment, Int) => CompressionExperiment): Element =
    label(cls := "compression-control", span(text <-- fullInfo.signals.textSignal(CompressionWorkbook(key))), select(disabled <-- locked,
      value <-- answer.signal.map(a => get(a).toString),
      CompressionAlgorithms.blockSizes.map(size => option(value := size.toString, s"$size × $size")),
      onChange.mapToValue --> (v => answer.update(a => set(a, v.toInt)))))

  private def controls: Element = initial match {
    case _: PhotoBudget => div(numberControl("photoSize", _.asInstanceOf[PhotoBudget].photoMB, (a, v) => a.asInstanceOf[PhotoBudget].copy(photoMB = v), 0.01, 1000000, false))
    case _: VideoBudget => div(cls := "compression-controls",
      numberControl("bitrate", _.asInstanceOf[VideoBudget].bitrateMbps, (a, v) => a.asInstanceOf[VideoBudget].copy(bitrateMbps = v), 0.01, 10000, false),
      numberControl("duration", _.asInstanceOf[VideoBudget].durationSeconds, (a, v) => a.asInstanceOf[VideoBudget].copy(durationSeconds = v.toInt), 1, 86400),
      numberControl("copies", _.asInstanceOf[VideoBudget].copies, (a, v) => a.asInstanceOf[VideoBudget].copy(copies = v.toInt), 1, 10000),
      numberControl("capacity", _.asInstanceOf[VideoBudget].capacityMB, (a, v) => a.asInstanceOf[VideoBudget].copy(capacityMB = v.toInt), 1, 1000000))
    case _: RunLengthText => div(
      textControl(_.asInstanceOf[RunLengthText].text, (a, text) => a.asInstanceOf[RunLengthText].edit(text)),
      pre(cls := "compression-output", text <-- answer.signal.map(a => CompressionAlgorithms.runs(a.asInstanceOf[RunLengthText].text)
        .map(r => s"(${r.symbol},${r.count})").mkString(" "))),
      p(text <-- fullInfo.signals.textSignal(CompressionWorkbook("rleCostNote"))),
      child <-- answer.signal.map(a => {
        val v = a.asInstanceOf[RunLengthText];
        ul(List("save50", "negativeSaving", "longRun").zipWithIndex.map((key, i) => li(if v.achieved.contains(i) then "✓ " else "○ ", text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey(s"widget.rle.challenges.$key"))))))
      }),
      h3(text <-- fullInfo.signals.textSignal(CompressionWorkbook("decodedText"))), pre(cls := "compression-output", text <-- answer.signal.map(a =>
        CompressionAlgorithms.decodeRuns(CompressionAlgorithms.runs(a.asInstanceOf[RunLengthText].text)))))
    case _: DictionaryText => div(
      dictionaryPlayback,
      child <-- answer.signal.map { a =>
        val v = a.asInstanceOf[DictionaryText]
        val tokens = CompressionAlgorithms.tokens(v.text)
        val words = tokens.scanLeft(0)((count, token) => if token.forall(_.isWhitespace) then count else count + 1).tail
        div(cls := "compression-dictionary-source", tokens.zip(words).map { (token, word) =>
          span(cls := (if !token.forall(_.isWhitespace) && word == v.step then "compression-active-word" else ""), token)
        })
      },
      textControl(_.asInstanceOf[DictionaryText].text, (a, text) => DictionaryText(text)),
      div(cls := "compression-controls",
        button(typ := "button", text <-- fullInfo.signals.textSignal(CompressionWorkbook("previousStep")), disabled <-- locked.combineWith(answer.signal).map((l, a) => l || a.asInstanceOf[DictionaryText].step == 0),
          onClick --> (_ => answer.update(a => {
            val v = a.asInstanceOf[DictionaryText];
            v.copy(step = v.step - 1)
          }))),
        button(typ := "button", text <-- fullInfo.signals.textSignal(CompressionWorkbook("nextStep")), disabled <-- locked.combineWith(answer.signal).map((l, a) => {
          val v = a.asInstanceOf[DictionaryText];
          l || v.step == CompressionAlgorithms.wordCount(v.text)
        }),
          onClick --> (_ => answer.update(a => {
            val v = a.asInstanceOf[DictionaryText];
            v.copy(step = v.step + 1)
          }))),
        button(typ := "button", text <-- fullInfo.signals.textSignal(CompressionWorkbook("allSteps")), disabled <-- locked,
          onClick --> (_ => answer.update(a => {
            val v = a.asInstanceOf[DictionaryText];
            v.copy(step = CompressionAlgorithms.wordCount(v.text))
          })))),
      button(typ := "button", text <-- fullInfo.signals.textSignal(CompressionWorkbook("tableExpand")), onClick --> (_ => tableExpanded.update(!_))),
      child <-- answer.signal.combineWith(tableExpanded.signal).map { (a, expanded) =>
        val v = a.asInstanceOf[DictionaryText]
        val result = CompressionAlgorithms.dictionary(v.text, v.step)
        val entries = result.dictionary.zipWithIndex.filter((word, i) => v.step < CompressionAlgorithms.wordCount(v.text) || result.encoded.exists(_.reference.contains(i + 1)))
        val shown = if expanded || entries.size <= 6 then entries else entries.take(3) ++ entries.takeRight(2)
        div(div(cls := "compression-table-wrap", table(thead(tr(th(text <-- fullInfo.signals.textSignal(CompressionWorkbook("dictionaryIndex"))), th(text <-- fullInfo.signals.textSignal(CompressionWorkbook("dictionaryWord"))))),
          tbody(shown.map((word, i) => tr(td(s"W${i + 1}"), td(word)))))),
          if shown.size < entries.size then p(text <-- fullInfo.signals.textSignal(CompressionWorkbook("moreDictionaryEntries"), Seq((entries.size - shown.size).toString))) else span(),
          pre(cls := "compression-output", result.display), h3(text <-- fullInfo.signals.textSignal(CompressionWorkbook("decodedText"))), pre(cls := "compression-output", result.decoded),
          p(text <-- fullInfo.signals.textSignal(CompressionWorkbook("dictionaryCostNote"), Seq(result.modelBytes.toString))))
      })
    case v: TextBits => div(p(text <-- fullInfo.signals.textSignal(CompressionWorkbook("bitsNote"))),
      div(cls := "compression-bit-grid",
        v.original.zipWithIndex.map { (character, index) =>
          div(cls := "compression-byte",
            code(character.toString), (0 until 8).map { bit =>
              val position = index * 8 + bit
              button(typ := "button", cls("compression-bit-selected") <-- answer.signal.map(_.asInstanceOf[TextBits].flippedBit.contains(position)), disabled <-- locked,
                aria.label := s"${index + 1}: ${bit + 1}", aria.pressed <-- answer.signal.map(_.asInstanceOf[TextBits].flippedBit.contains(position).toString),
                text <-- answer.signal.map(a => ((a.asInstanceOf[TextBits].bytes(index) >> (7 - bit)) & 1).toString),
                onClick --> (_ => answer.update(a => {
                  val current = a.asInstanceOf[TextBits];
                  current.copy(flippedBit = if current.flippedBit.contains(position) then None else Some(position))
                })))
            })
        }
      ))
    case v: ImageBlocks => div(
      if v.comparison.nonEmpty then div(
        p(s"test.txt: ${v.comparison.get.textBytes} Bytes · Screenshot.jpg: ${v.comparison.get.imageBytes} Bytes"),
        v.comparison.get.note.fold[Element](span())(note => p(text <-- fullInfo.signals.textSignal(note))),
        numberControl(CreateCompressionWorkbook.sourceKey("widget.textVsJpeg.zoomLabel"), _.asInstanceOf[ImageBlocks].zoom, (a, z) => a.asInstanceOf[ImageBlocks].copy(zoom = z.toInt), 100, 400)) else span(),
      div(cls := "compression-controls", blockControl("brightnessBlocks", _.asInstanceOf[ImageBlocks].luminanceBlock, (a, b) => {
        val v = a.asInstanceOf[ImageBlocks];
        v.copy(luminanceBlock = b, chromaBlock = if v.separateChannels then v.chromaBlock else b)
      }), if v.separateChannels then blockControl("colorBlocks", _.asInstanceOf[ImageBlocks].chromaBlock, (a, b) => a.asInstanceOf[ImageBlocks].copy(chromaBlock = b)) else span()),
      CompressionImageView(fullInfo, v.imageResource, answer.signal.map(_.asInstanceOf[ImageBlocks])).getDomElement(),
      if v.comparison.nonEmpty then p(text <-- fullInfo.signals.textSignal(CompressionWorkbook("imageTextComparison"), answer.signal.map { a =>
        val state = a.asInstanceOf[ImageBlocks]
        val bytes = math.max(1L, math.round(v.comparison.get.imageBytes * state.estimatePercent / 100.0))
        val textBytes = v.comparison.get.textBytes
        Seq(bytes.toString, textBytes.toString, (bytes - textBytes).toString)
      })) else span(),
      p(text <-- fullInfo.signals.textSignal(CompressionWorkbook("jpegModelNote"))),
      child <-- answer.signal.map(a => {
        val v = a.asInstanceOf[ImageBlocks];
        if v.comparison.nonEmpty then p(text <-- fullInfo.signals.textSignal(CompressionWorkbook("estimatedSize"), Seq(v.estimatePercent.toString))) else if v.separateChannels then ul(v.challenges.zipWithIndex.map((done, i) => li(if done then "✓ " else "○ ", text <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey(s"lossy.task3.challenge${i + 1}"))))), li(text <-- fullInfo.signals.textSignal(CompressionWorkbook("estimatedSize"), Seq(v.estimatePercent.toString)))) else p(text <-- fullInfo.signals.textSignal(CompressionWorkbook("blockSizeSummary"), Seq((v.imageWidth * v.imageHeight * 24).toString, (v.sampleBytes * 8).toString, ((v.imageWidth * v.imageHeight * 3 - v.sampleBytes) * 8).toString)))
      }))
    case _: ArchiveBudget => div(cls := "compression-controls",
      numberControl("fileCount", _.asInstanceOf[ArchiveBudget].fileCount, (a, v) => a.asInstanceOf[ArchiveBudget].copy(fileCount = v.toInt), 1, 10000),
      numberControl("fileSize", _.asInstanceOf[ArchiveBudget].bytesPerFile, (a, v) => a.asInstanceOf[ArchiveBudget].copy(bytesPerFile = v.toInt), 1, 10000000),
      numberControl("archiveOverhead", _.asInstanceOf[ArchiveBudget].archiveOverhead, (a, v) => a.asInstanceOf[ArchiveBudget].copy(archiveOverhead = v.toInt), 0, 10000000),
      numberControl("openTime", _.asInstanceOf[ArchiveBudget].openMilliseconds, (a, v) => a.asInstanceOf[ArchiveBudget].copy(openMilliseconds = v.toInt), 0, 10000),
      numberControl("transferRate", _.asInstanceOf[ArchiveBudget].bytesPerSecond, (a, v) => a.asInstanceOf[ArchiveBudget].copy(bytesPerSecond = v.toInt), 1, 1000000000),
      p(text <-- fullInfo.signals.textSignal(CompressionWorkbook("archiveCostNote"))))
    case v: StorageStudy => div(
      label(span(text <-- fullInfo.signals.textSignal(CompressionWorkbook("storageScenario"))), select(disabled <-- locked,
        value <-- answer.signal.map(_.asInstanceOf[StorageStudy].selected.toString),
        v.packages.zipWithIndex.map((p, i) => option(value := i.toString, text <-- fullInfo.signals.textSignal(p.label))),
        onChange.mapToValue --> (value => answer.update(a => a.asInstanceOf[StorageStudy].copy(selected = value.toInt))))),
      child <-- answer.signal.map { a =>
        val v = a.asInstanceOf[StorageStudy]
        val total = v.current.megabytes.toDouble
        val widths = v.current.files.map(_.megabytes / total * 1000)
        val blocks = v.current.files.zip(widths.scanLeft(0.0)(_ + _)).zipWithIndex.map { case ((f, left), i) =>
          svg.g(svg.titleTag(s"${f.name}: ${f.megabytes} MB"),
            svg.rect(svg.x := left.toString, svg.y := "0", svg.width := widths(i).toString, svg.height := "120", svg.cls := s"compression-area compression-area-${i % 4}"))
        }
        div(div(role := "img", aria.label <-- fullInfo.signals.textSignal(CompressionWorkbook("storageMap")), svg.svg(svg.viewBox := "0 0 1000 120", svg.cls := "compression-treemap", blocks)),
          div(cls := "compression-table-wrap", table(thead(tr(List("storageName", "storageSize", "storageInformation").map(k => th(text <-- fullInfo.signals.textSignal(CompressionWorkbook(k)))))),
            tbody(v.current.files.map(f => tr(td(f.name), td(f.megabytes.toString), td(text <-- fullInfo.signals.textSignal(f.information))))))))
      })
    case _ => activities.getDomElement()
  }

  private val tableExpanded = Var(false)
  private val playing = Var(false)
  private val speed = Var(700)

  private def dictionaryPlayback: Element = div(
    button(typ := "button", disabled <-- locked, text <-- LabelSelection(playing.signal, Seq("pause", "play"), (key => fullInfo.signals.textSignal(CompressionWorkbook(key))))(p => Some(if p then "pause" else "play")), onClick --> (_ => playing.update(!_))),
    label(span(text <-- fullInfo.signals.textSignal(CompressionWorkbook("speed"))), input(typ := "range", minAttr := "200", maxAttr := "1400", stepAttr := "100", value <-- speed.signal.map(_.toString), disabled <-- locked, onInput.mapToValue --> (v => speed.set(v.toInt)))),
    onMountCallback(ctx => {
      val elapsed = Var(0)
      EventStream.periodic(100).withCurrentValueOf(locked).foreach { (_, isLocked) =>
        if playing.now() && !isLocked then {
          elapsed.update(_ + 100)
          if elapsed.now() >= speed.now() then {
            elapsed.set(0);
            answer.update(a => {
              val v = a.asInstanceOf[DictionaryText];
              val total = CompressionAlgorithms.wordCount(v.text);
              if v.step >= total then {
                playing.set(false);
                v
              } else v.copy(step = v.step + 1)
            })
          }
        }
      }(using ctx.owner)
    }))

  override def getDomElement(): Element = div(onUnmountCallback(_ => unmount()), cls := "compression-editor",
    controls,
    p(cls := "compression-summary", role := "status", aria.live := "polite", text <-- summary(fullInfo, answer.signal)),
    button(typ := "button", disabled <-- locked, text <-- fullInfo.signals.textSignal(CompressionWorkbook("resetExperiment")), onClick --> (_ => {
      playing.set(false);
      activities.stop();
      answer.set(initial);
      resetDrafts.writer.onNext(())
    })))

  private def unmount(): Unit = {
    playing.set(false);
    activities.stop()
  }

  override def dismissOnOutsideClick: Boolean = false
}
