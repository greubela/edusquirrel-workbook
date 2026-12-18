package it.evadid.homepage.webElements.editor.qr

import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.workbook.abstractions.InteractionEditorLabel

import it.evadid.core.datastructures.language.LanguageMapContentId

import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.workbook.control.DraftText
import it.evadid.workbook.interactions.qr.QrCodeRequirements
import it.evadid.workbook.interactions.qr.{QrCode, QrCodeRegion, QrErrorCorrection}
import com.raquo.laminar.codecs.StringAsIsCodec

/** Text edits are live. Invalid drafts stay visible but never replace the last valid saved symbol. */
case class QrCodeEditor(fullInfo: FullInfo, answer: Var[QrCode], requirements: QrCodeRequirements) extends Editor[QrCode] {
  private val editorState = new QrCodeEditorState(answer)

  import editorState.*

  private def labelText(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

  private def choice(labelId: LanguageMapContentId, current: Var[Option[Int]], choices: Range): Element = label(
    span(text <-- labelText(labelId)),
    select(
      value <-- current.signal.map(_.fold("")(_.toString)),
      onChange.mapToValue --> { v => current.set(v.toIntOption); updateCode() },
      option(value := "", text <-- labelText(InteractionEditorLabel.QrEditor("Automatic"))),
      choices.map(i => option(value := i.toString, i.toString))
    )
  )

  override def getDomElement(): Element = div(
    cls := "qr-editor",
    onMountCallback { ctx =>
      // Restored/synchronized state also updates an already constructed editor.
      answer.signal.changes.foreach { code =>
        // The text follows the answer as every draft does; whether it fits also depends on the options, so the
        // editor keeps its own state (QrCodeEditorState) rather than a ParsedDraft.
        val shown = DraftText.following[String](draft.now(), code.text, identity, Some(_))
        if shown != draft.now() then {
          draft.set(shown)
          error.set(false)
        }
        errorCorrection.set(code.config.errorCorrection)
      }(using ctx.owner)
    },
    h2(text <-- labelText(InteractionEditorLabel.QrEditor("Title"))),
    div(cls := "qr-editor__controls",
      label(span(text <-- labelText(InteractionEditorLabel.QrEditor("Text"))), textArea(
        rows := 5,
        value <-- draft.signal,
        onInput.mapToValue --> { v => draft.set(v); updateCode() }
      )),
      div(cls := "qr-editor__options",
        label(span(text <-- labelText(InteractionEditorLabel.QrEditor("ErrorCorrection"))), select(
          value <-- errorCorrection.signal.map(_.toString),
          onChange.mapToValue --> { v => errorCorrection.set(QrErrorCorrection.valueOf(v)); updateCode() },
          QrErrorCorrection.values.toList.map(e => option(value := e.toString, e.toString))
        )),
        choice(InteractionEditorLabel.QrEditor("Version"), versionChoice, 1 to 40),
        choice(InteractionEditorLabel.QrEditor("Mask"), maskChoice, 0 to 7)
      ),
      p(cls := "qr-editor__error", role := "alert",
        child <-- error.signal.map(invalid => if invalid then
          span(text <-- labelText(InteractionEditorLabel.QrEditor("TooLarge"))) else span())
      )
    ),
    div(cls := "qr-editor__result",
      child <-- error.signal.map(invalid => if invalid then
        div(cls := "qr-editor__invalid", text <-- labelText(InteractionEditorLabel.QrEditor("InvalidPreview")))
      else QrCodeView.preview(fullInfo, answer.signal, requirements))
    )
  )

  override def dismissOnOutsideClick: Boolean = false
}

/** SVG geometry stays in code; colors, size and crisp rendering live in CSS. */
object QrCodeView {
  def regionClass(region: QrCodeRegion): String =
    "qr-region--" + region.toString.replaceAll("([a-z])([A-Z])", "$1-$2").toLowerCase

  /** The legend entry naming `region`. */
  def regionLabel(region: QrCodeRegion): LanguageMapContentId = region match {
    case QrCodeRegion.Finder => InteractionEditorLabel.QrEditor("RegionFinder")
    case QrCodeRegion.Separator => InteractionEditorLabel.QrEditor("RegionSeparator")
    case QrCodeRegion.Timing => InteractionEditorLabel.QrEditor("RegionTiming")
    case QrCodeRegion.Alignment => InteractionEditorLabel.QrEditor("RegionAlignment")
    case QrCodeRegion.Format => InteractionEditorLabel.QrEditor("RegionFormat")
    case QrCodeRegion.Version => InteractionEditorLabel.QrEditor("RegionVersion")
    case QrCodeRegion.FixedDark => InteractionEditorLabel.QrEditor("RegionFixedDark")
    case QrCodeRegion.Encoding => InteractionEditorLabel.QrEditor("RegionEncoding")
    case QrCodeRegion.Data => InteractionEditorLabel.QrEditor("RegionData")
    case QrCodeRegion.ErrorCorrection => InteractionEditorLabel.QrEditor("RegionErrorCorrection")
    case QrCodeRegion.Remainder => InteractionEditorLabel.QrEditor("RegionRemainder")
  }

  def pathData(code: QrCode, region: Option[QrCodeRegion] = None): String = (for {
    y <- 0 until code.size
    x <- 0 until code.size if code.isDark(x, y) && region.forall(_ == code.regionAt(x, y))
  } yield s"M${x + 4},${y + 4}h1v1h-1z").mkString

  def symbol(code: QrCode): Element = svg.svg(
    svg.cls := "qr-symbol",
    svg.viewBox := s"0 0 ${code.size + 8} ${code.size + 8}",
    svg.svgAttr("role", StringAsIsCodec, None) := "img",
    svg.titleTag(s"QR · ${code.byteCount} bytes · v${code.config.version} · ${code.config.errorCorrection} · mask ${code.config.mask}"),
    QrCodeRegion.values.toList.map(region =>
      svg.path(svg.cls := regionClass(region), svg.d := pathData(code, Some(region))))
  )

  def preview(fullInfo: FullInfo, code: Signal[QrCode], requirements: QrCodeRequirements): Element = {
    div(cls := "qr-preview",
      child <-- code.map(symbol),
      ul(cls := "qr-legend",
        children <-- code.map(q => QrCodeRegion.values.toList.filter(region => region != QrCodeRegion.Separator && q.regions.flatten.contains(region)).map(region =>
          li(cls := regionClass(region), text <-- fullInfo.signals.textSignal(regionLabel(region)))
        ))
      ),
      p(text <-- code.map(q => s"${q.byteCount} bytes · v${q.config.version} · ${q.config.errorCorrection} · mask ${q.config.mask}")),
      div(role := "status", aria.live := "polite",
        children <-- code.map(q => requirements.evaluate(q).map(result =>
          p(cls := (if result.passed then "qr-requirement is-passed" else "qr-requirement"),
            span(if result.passed then "✓ " else "○ "),
            span(text <-- fullInfo.signals.textSignal(result.label)),
            s": ${result.expected}"
          )
        ).toList)
      )
    )
  }
}
