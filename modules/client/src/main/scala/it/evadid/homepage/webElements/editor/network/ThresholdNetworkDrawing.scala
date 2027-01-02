package it.evadid.homepage.webElements.editor.network

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.StringAsIsCodec
import it.evadid.core.datastructures.geometry.{Bounds, Point}
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.number.DecimalText
import it.evadid.homepage.control.model.FullInfo
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.network.NeuralNetwork.Connection
import it.evadid.workbook.interactions.network.{NetworkChoice, NetworkDataset, NeuralNetwork, ThresholdNetworkLayout}

/** A network of thresholds over the small images of `dataset` ([[ThresholdNetworkLayout]]): a neuron of the first layer
  * is a card with the image's pixels, those it is connected to marked, and every neuron names its threshold. `values`
  * shows an image and which neurons it makes active. With `editing`, a click on a card's pixel connects or cuts it, one
  * on a card opens the field of its threshold, and one on another neuron the fields of its weights and its threshold.
  */
final class ThresholdNetworkDrawing(fullInfo: FullInfo, dataset: NetworkDataset, network: Signal[NeuralNetwork],
    values: Signal[Option[Seq[Seq[Double]]]], classes: Signal[Seq[String]], editing: Option[NetworkDrawing.Editing]) {

  private val layout: Signal[ThresholdNetworkLayout] = network.map(_.layers).distinct.map(ThresholdNetworkLayout(_, dataset.width, dataset.height))

  /** The neuron whose weights are changed. */
  private val chosen: Signal[Option[NetworkChoice.Neuron]] = editing.fold[Signal[Option[NetworkChoice.Neuron]]](Val(None))(
    _.choice.signal.map(_.collect { case neuron: NetworkChoice.Neuron => neuron }).distinct)

  private val thresholdName = text(InteractionEditorLabel.NetworkEditor("Threshold"))

  private def text(id: LanguageMapContentId, values: String*): Signal[String] =
    if values.isEmpty then fullInfo.signals.textSignal(id) else fullInfo.signals.textSignal(id, values)

  /** What a neuron is called: an output by its class, others by their number. */
  private def name(layers: Seq[Int], layer: Int, neuron: Int): Signal[String] =
    if layer == layers.size - 1 then classes.map(_.lift(neuron).getOrElse((neuron + 1).toString))
    else text(InteractionEditorLabel.NetworkEditor("Neuron"), (neuron + 1).toString)

  def element: HtmlElement = NetworkDrawing.frame(layout.map(at => (at.width, at.height)), editing,
    child <-- layout.map(drawing),
    editing.map(edit => children <-- chosen.combineWith(layout).distinct.map((choice, at) => choice.toSeq.flatMap(fields(edit, at, _)))))

  /** The fields of the chosen neuron: its weights on their connections, where it is none of the cards, and its threshold. */
  private def fields(edit: NetworkDrawing.Editing, layout: ThresholdNetworkLayout, choice: NetworkChoice.Neuron): Seq[HtmlElement] = {
    val NetworkChoice.Neuron(layer, index) = choice
    val own = name(layout.layers, layer, index)
    val weights = if layer == 1 then Nil else layout.connections(layer).filter(_.to == index).map(connection =>
      div(cls := "network-weight", NetworkDrawing.place(layout.field(connection), layout.width, layout.height),
        edit.field(connection, name(layout.layers, connection.layer, connection.from).combineWith(own).map((from, to) => s"$from → $to"))))
    val bias = Connection(layer - 1, layout.layers(layer - 1), index)
    val at = if layer == 1 then layout.cardThreshold(index) else layout.threshold(layer, index)
    weights :+ div(cls := "network-weight network-weight--threshold", NetworkDrawing.place(at, layout.width, layout.height),
      edit.threshold(bias, thresholdName.combineWith(own).map((threshold, neuron) => s"$neuron: $threshold")))
  }

  private def drawing(layout: ThresholdNetworkLayout): Element = {
    def line(connection: Connection, weight: Double, strongest: Double) =
      NetworkDrawing.line(layout.start(connection), layout.end(connection), weight, weight.abs / strongest)

    // None while the network has other layers than the drawing, which then is about to be replaced.
    val lines = network.combineWith(chosen).map((current, choice) => if current.layers != layout.layers then Nil else {
      val connections = layout.neuronLayers.flatMap(layout.connections).flatMap(connection => current.weight(connection).map(connection -> _))
      val strongest = connections.map(_._2.abs).maxOption.filter(_ > 0).getOrElse(1.0)
      val (own, others) = connections.partition((connection, _) => choice.contains(NetworkChoice.Neuron(connection.layer + 1, connection.to)))
      Seq(svg.g(svg.cls("network-drawing__background") := own.nonEmpty, others.map((connection, weight) => line(connection, weight, strongest))),
        svg.g(svg.cls := "network-drawing__chosen", own.map((connection, weight) => line(connection, weight, strongest))))
    })

    svg.svg(svg.cls := "network-drawing__graph", svg.viewBox := s"0 0 ${layout.width} ${layout.height}", svg.role := "group",
      svg.svgAttr("aria-label", StringAsIsCodec, None) <-- text(InteractionEditorLabel.NetworkEditor("Drawing")),
      editing.map(edit => onClick --> (_ => edit.choice.set(None))),
      svg.g((0 until layout.layers(1)).map { neuron =>
        val (start, end) = layout.imageLine(neuron)
        svg.line(svg.cls := "network-edge--image", svg.x1 := start.x.toString, svg.y1 := start.y.toString, svg.x2 := end.x.toString, svg.y2 := end.y.toString)
      }),
      svg.g(children <-- lines),
      svg.g(layout.image.zipWithIndex.map((cell, pixel) => box(cell, "network-pixel",
        svg.cls("network-pixel--on") <-- values.map(_.flatMap(_.headOption).flatMap(_.lift(pixel)).exists(_ >= 0.5))))),
      (0 until layout.layers(1)).map(card(layout, _)),
      layout.neuronLayers.flatMap(layer => (0 until layout.layers(layer)).map(neuron(layout, layer, _))))
  }

  /** Whether the shown image makes a neuron active. */
  private def active(layer: Int, index: Int): Modifier[SvgElement] =
    svg.cls("network-neuron--active") <-- values.map(_.flatMap(_.lift(layer)).flatMap(_.lift(index)).exists(_ > 0))

  /** The threshold of a neuron as text. */
  private def threshold(layer: Int, index: Int, at: Point[Double]): SvgElement = svg.text(svg.cls := "network-neuron__threshold",
    svg.x := at.x.toString, svg.y := at.y.toString, child.text <-- network.map(current => current.weight(current.bias(layer, index)).fold("")(bias => DecimalText(-bias + 0.0)))
      .combineWith(thresholdName).map((value, name) => s"$name $value"))

  private def choosable(layout: ThresholdNetworkLayout, layer: Int, index: Int): Modifier[SvgElement] =
    editing.map(edit => NetworkDrawing.choosable(edit.choice, NetworkChoice.Neuron(layer, index), name(layout.layers, layer, index)))

  private def card(layout: ThresholdNetworkLayout, index: Int): SvgElement = {
    val title = layout.cardName(index)
    svg.g(svg.cls := "network-neuron", active(1, index),
      svg.g(box(layout.card(index), "network-neuron__body", svg.rx := "6"), choosable(layout, 1, index),
        svg.text(svg.cls := "network-neuron__name", svg.x := title.x.toString, svg.y := title.y.toString, child.text <-- name(layout.layers, 1, index)),
        threshold(1, index, layout.cardThreshold(index))),
      layout.cardPixels(index).zipWithIndex.map { (cell, pixel) =>
        val connection = Connection(0, pixel, index)
        val connected = network.map(_.weight(connection).exists(_ != 0)).distinct
        box(cell, "network-pixel network-pixel--input", svg.cls("network-pixel--on") <-- connected,
          editing.map(edit => toggle(edit, layout, connection, connected)))
      })
  }

  /** Makes a pixel in a card a button that connects or cuts it; the Tab key reaches the pixels of the chosen card. */
  private def toggle(edit: NetworkDrawing.Editing, layout: ThresholdNetworkLayout, connection: Connection, connected: Signal[Boolean]): Modifier[SvgElement] = {
    val choice = NetworkChoice.Neuron(1, connection.to)
    val place = text(InteractionEditorLabel.PixelEditor("Coordinate"), (connection.from / layout.columns + 1).toString, (connection.from % layout.columns + 1).toString)

    def press(): Unit = {
      edit.choice.set(Some(choice))
      edit.toggle(connection)
    }

    Seq[Modifier[SvgElement]](svg.cls := "network-pixel--choice", svg.role := "button",
      svg.svgAttr("tabindex", StringAsIsCodec, None) <-- chosen.map(current => if current.contains(choice) then "0" else "-1"),
      svg.svgAttr("aria-pressed", StringAsIsCodec, None) <-- connected.map(_.toString),
      svg.svgAttr("aria-label", StringAsIsCodec, None) <-- name(layout.layers, 1, connection.to).combineWith(place).map((neuron, pixel) => s"$neuron: $pixel"),
      onClick.stopPropagation --> (_ => press()),
      onKeyDown.filter(event => event.key == "Enter" || event.key == " ").preventDefault --> (_ => press()))
  }

  private def neuron(layout: ThresholdNetworkLayout, layer: Int, index: Int): SvgElement = {
    val at = layout.position(layer, index)
    svg.g(svg.cls := "network-neuron", active(layer, index), choosable(layout, layer, index),
      svg.circle(svg.cls := "network-neuron__body", svg.cx := at.x.toString, svg.cy := at.y.toString, svg.r := ThresholdNetworkLayout.radius.toString),
      svg.text(svg.cls := "network-neuron__label", svg.x := at.x.toString, svg.y := at.y.toString,
        child.text <-- (if layer == layout.layers.size - 1 then name(layout.layers, layer, index) else Val((index + 1).toString))),
      threshold(layer, index, layout.threshold(layer, index)))
  }

  private def box(bounds: Bounds[Double], name: String, more: Modifier[SvgElement]*): SvgElement = svg.rect(svg.cls := name,
    svg.x := bounds.startX.toString, svg.y := bounds.startY.toString, svg.width := bounds.width.toString, svg.height := bounds.height.toString, more)
}
