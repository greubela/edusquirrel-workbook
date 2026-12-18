package it.evadid.homepage.webElements.editor.compression

import it.evadid.workbook.abstractions.WorkbookContentLabel.CompressionWorkbook
import it.evadid.workbook.content.wip.CreateCompressionWorkbook
import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.workbook.interactions.compression.*
import org.scalajs.dom

import scala.collection.immutable.ArraySeq
import scala.util.Try

/** Full-resolution source pixels and partial edge blocks; canvas data is never saved as an answer. */
case class CompressionImageView(fullInfo: FullInfo, imageResource: String, settings: Signal[ImageBlocks]) extends HtmlAppElement {
  override def getDomElement(): Element = {
    val failed = Var(false)
    /** The loaded image's pixels; set once it has been drawn. */
    val source = Var(Option.empty[dom.ImageData])
    /** The loading image while the canvas is mounted; unmounting detaches its handler. */
    val image = Var(Option.empty[dom.HTMLImageElement])
    div(cls := "compression-image-comparison",
      img(src := fullInfo.contentControl.fileFactory.relativeToTechnicalResources(imageResource).asUrlString,
        alt <-- fullInfo.signals.textSignal(CompressionWorkbook(CreateCompressionWorkbook.sourceKey("widget.blockSize.original"))), cls := "compression-original-image"),
      div(cls := "compression-image-viewport", canvasTag(aria.label <-- fullInfo.signals.textSignal(CompressionWorkbook("imagePreview")),
        onMountCallback(ctx => {
          val canvas = ctx.thisNode.ref;
          val context = canvas.getContext("2d").asInstanceOf[dom.CanvasRenderingContext2D]
          settings.combineWith(source.signal).foreach { (value, loaded) =>
            loaded.foreach { source =>
              val width = source.width;
              val height = source.height
              val pixels = ArraySeq.tabulate(width * height)(i => (source.data(i * 4).toInt, source.data(i * 4 + 1).toInt, source.data(i * 4 + 2).toInt))
              val shown = CompressionAlgorithms.imageBlocks(pixels, width, height, value.luminanceBlock, value.chromaBlock, value.separateChannels)
              val output = context.createImageData(width, height)
              shown.indices.foreach { i =>
                val (r, g, b) = shown(i)
                output.data(i * 4) = r;
                output.data(i * 4 + 1) = g;
                output.data(i * 4 + 2) = b;
                output.data(i * 4 + 3) = 255
              }
              context.putImageData(output, 0, 0)
              canvas.style.width = s"${value.zoom}%";
              canvas.style.maxWidth = "none"
            }
          }(using ctx.owner)
          val loading = dom.document.createElement("img").asInstanceOf[dom.HTMLImageElement]
          image.set(Some(loading))
          loading.onload = (_: dom.Event) => if image.now().contains(loading) then Try {
            canvas.width = loading.naturalWidth;
            canvas.height = loading.naturalHeight
            context.drawImage(loading, 0, 0)
            source.set(Some(context.getImageData(0, 0, canvas.width, canvas.height)))
          }.failed.foreach(_ => failed.set(true))
          loading.addEventListener("error", (_: dom.Event) => if image.now().contains(loading) then failed.set(true))
          loading.src = fullInfo.contentControl.fileFactory.relativeToTechnicalResources(imageResource).asUrlString
        }), onUnmountCallback(_ => {
          image.now().foreach(_.onload = null);
          image.set(None)
        }))),
      p(role := "status", text <-- LabelSelection(failed.signal.combineWith(source.signal.map(_.nonEmpty)), Seq("imageLoadFailed", "imageLoading"),
        (key => fullInfo.signals.textSignal(CompressionWorkbook(key))))((error, loaded) => if error then Some("imageLoadFailed") else Option.when(!loaded)("imageLoading"))))
  }
}
