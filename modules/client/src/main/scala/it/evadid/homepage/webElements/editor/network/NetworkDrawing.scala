package it.evadid.homepage.webElements.editor.network

import com.raquo.laminar.api.L.*
import com.raquo.laminar.codecs.StringAsIsCodec
import it.evadid.core.datastructures.geometry.Point
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.DrawingPointer
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.network.NeuralNetwork.Connection
import it.evadid.workbook.interactions.network.{NetworkChoice, NetworkLayout, NetworkTrainingInteraction, NeuralNetwork}
import org.scalajs.dom

/** A network drawn as NetVisard draws it ([[NetworkLayout]]): blue connections carry positive weights, red ones negative
  * weights, the stronger the larger. Pointing at a connection shows its weight. `values` colours the neurons by their
  * values for an image and `classes` names the output neurons. With `editing`, a click on a connection opens the field of
  * its weight, and one on a neuron behind the input the fields of all weights into it, each on its connection; the
  * drawing is then as large as these fields need, and the place it stands in scrolls.
  */
final class NetworkDrawing(fullInfo: FullInfo, network: Signal[NeuralNetwork], values: Signal[Option[Seq[Seq[Double]]]] = Val(None),
    classes: Signal[Seq[String]] = Val(Nil), editing: Option[NetworkDrawing.Editing] = None) {

  import NetworkDrawing.*

  private def layoutOf(layers: Seq[Int]): NetworkLayout =
    if editing.isEmpty then NetworkLayout(layers) else NetworkLayout.withFieldRoom(layers)

  /** The current network's layout. */
  private val layout: Signal[NetworkLayout] = network.map(_.layers).distinct.map(layoutOf)

  /** The connection pointed at, and where. */
  private val pointed = Var(Option.empty[(Connection, Point[Double])])

  private val names = NetworkDrawing.names(fullInfo)

  /** The connection pointed at with its weight and where it is pointed at, while the network has it. */
  private val pointedWeight: Signal[Option[(Connection, Double, Point[Double])]] =
    pointed.signal.combineWith(network).map((pointedAt, current) =>
      pointedAt.flatMap((connection, at) => current.weight(connection).map((connection, _, at)))).distinct

  private def point(layout: NetworkLayout, event: dom.MouseEvent): Unit = {
    val pointer = DrawingPointer.of(event, event.currentTarget.asInstanceOf[dom.Element], layout.width, layout.height)
    pointed.set(layout.connectionNear(pointer.at, pointerReach * pointer.perPixel).map(_ -> pointer.at))
  }

  /** The chosen connections. */
  private val chosen: Signal[Seq[Connection]] = editing.fold[Signal[Seq[Connection]]](Val(Nil))(_.choice.signal
    .combineWith(layout).map((choice, at) => choice.toSeq.flatMap(at.chosen)).distinct)

  def element: HtmlElement = frame(layout.map(at => (at.width, at.height)), editing,
    child <-- layout.map(drawing),
    child.maybe <-- pointedWeight.combineWith(network, names, chosen).map((pointedAt, current, name, open) =>
      pointedAt.filter((connection, _, _) => open != Seq(connection)).map((connection, weight, at) =>
        weightLabel(layoutOf(current.layers), at, connection, weight, name(current.layers, _, _)))),
    editing.map(edit => children <-- edit.choice.signal.combineWith(layout).distinct.map((choice, at) =>
      choice.toSeq.flatMap(fields(edit, at, _)))))

  /** The fields of the chosen weights on their connections: a single one with its connection's name. */
  private def fields(edit: Editing, layout: NetworkLayout, choice: NetworkChoice): Seq[HtmlElement] = {
    def named(connection: Connection) = names.map(name =>
      s"${name(layout.layers, connection.layer, connection.from)} → ${name(layout.layers, connection.layer + 1, connection.to)}")
    def at(pos: Point[Double]) = place(pos, layout.width, layout.height)
    choice match {
      case NetworkChoice.Weight(_) => layout.chosen(choice).map(connection => div(cls := "network-weight network-weight--single",
        at(layout.start(connection).between(layout.end(connection), 0.5)), span(text <-- named(connection)), edit.field(connection, named(connection)),
        onMountCallback(context => Option(context.thisNode.ref.querySelector("input")).foreach(_.asInstanceOf[dom.html.Input].select()))))
      case NetworkChoice.Neuron(_, _) => layout.fieldColumn(layout.chosen(choice)).map((connection, pos) =>
        div(cls := "network-weight", at(pos), edit.field(connection, named(connection))))
    }
  }

  private def drawing(layout: NetworkLayout): Element = svg.svg(svg.cls := "network-drawing__graph",
    svg.viewBox := s"0 0 ${layout.width} ${layout.height}",
    svg.role := "group", svg.svgAttr("aria-label", StringAsIsCodec, None) <-- label(fullInfo, InteractionEditorLabel.NetworkEditor("Drawing")),
    onMouseMove --> (event => point(layout, event)),
    onMouseLeave --> (_ => pointed.set(None)),
    editing.map(edit => Seq[Modifier[SvgElement]](
      svg.cls("network-drawing__graph--choice") <-- pointed.signal.map(_.nonEmpty),
      onClick --> (_ => edit.choice.set(pointed.now().map((connection, _) => NetworkChoice.Weight(connection)))))),
    svg.g(svg.cls("network-drawing__background") <-- chosen.map(_.nonEmpty), children <-- network.map(lines(layout, _, layout.layers.indices.init.flatMap(layout.connections)))),
    svg.g(svg.cls := "network-drawing__chosen", children <-- network.combineWith(chosen).map(lines(layout, _, _))),
    svg.g(children <-- pointedWeight.map(_.toSeq.map((connection, weight, _) => line(layout.start(connection), layout.end(connection), weight, strength = 1, "network-edge--pointed")))),
    layout.layers.indices.flatMap(layer => (0 until layout.neurons(layer)).map(neuron(layout, layer, _))))

  private def lines(layout: NetworkLayout, network: NeuralNetwork, connections: Seq[Connection]): Seq[SvgElement] =
    if network.layers != layout.layers then Nil
    else {
      val strongest = network.weights.flatMap(_.flatten).map(_.abs).maxOption.filter(_ > 0).getOrElse(1.0)
      connections.flatMap(connection =>
        network.weight(connection).map(weight => line(layout.start(connection), layout.end(connection), weight, weight.abs / strongest)))
    }

  private def neuron(layout: NetworkLayout, layer: Int, index: Int): SvgElement = {
    val at = layout.position(layer, index)
    val bias = layout.isBias(layer, index)
    val value = values.map(_.flatMap(_.lift(layer)).flatMap(_.lift(index)))
    val choosing = editing.map(_.choice).filter(_ => layer > 0 && !bias)
    val choice = NetworkChoice.Neuron(layer, index)
    svg.g(svg.cls := "network-neuron", svg.cls("network-neuron--bias") := bias,
      svg.circle(svg.cls := "network-neuron__body", svg.cx := at.x.toString, svg.cy := at.y.toString, svg.r := layout.radius(layer).toString),
      svg.circle(svg.cx := at.x.toString, svg.cy := at.y.toString, svg.r := layout.radius(layer).toString,
        svg.cls <-- value.map(shown => s"network-neuron__value network-neuron__value--${sign(shown.getOrElse(0))}"),
        svg.opacity <-- value.map(_.fold(0.0)(_.abs.min(1)).toString)),
      Option.when(bias && layout.radius(layer) >= biasTextRadius)(svg.text(svg.x := at.x.toString, svg.y := at.y.toString, "1")),
      Option.when(layer == layout.layers.size - 1)(svg.text(svg.x := (at.x + layout.radius(layer) + 6).toString, svg.y := at.y.toString, child.text <-- classes.map(_.lift(index).getOrElse("")))),
      choosing.map(choosable(_, choice, names.map(_(layout.layers, layer, index)))))
  }

  /** The weight beside the pointer, `at`. */
  private def weightLabel(layout: NetworkLayout, at: Point[Double], connection: Connection, weight: Double, name: (Int, Int) => String): HtmlElement =
    div(cls := "network-drawing__weight",
      left := s"${100 * at.x / layout.width}%", top := s"${100 * at.y / layout.height}%",
      text <-- label(fullInfo, InteractionEditorLabel.NetworkEditor("WeightOf")).map(_.filledIn(Seq(shown(weight), name(connection.layer, connection.from),
        name(connection.layer + 1, connection.to)))))
}

object NetworkDrawing {
  /** Changing the network in the drawing: what is chosen, the field of a connection's weight, named for screen readers,
    * the one of the threshold that a bias connection holds, and connecting or cutting a connection of weight 1 or 0.
    */
  final case class Editing(choice: Var[Option[NetworkChoice]], field: (Connection, Signal[String]) => HtmlElement,
      threshold: (Connection, Signal[String]) => HtmlElement, toggle: Connection => Unit)

  /** How close to a connection, in screen pixels, the pointer has to be. */
  private val pointerReach = 6.0
  /** The smallest neuron that has room for the bias's 1. */
  private val biasTextRadius = 8.0

  /** The box of a drawing of this size, with its fields above it; with `editing` as large as these need, and Escape
    * closes them.
    */
  def frame(size: Signal[(Double, Double)], editing: Option[Editing], content: Modifier[HtmlElement]*): HtmlElement =
    div(cls := "network-drawing", cls("network-drawing--editing") := editing.nonEmpty,
      styleProp("--layout-width") <-- size.map(_._1.toString), styleProp("--layout-height") <-- size.map(_._2.toString),
      editing.map(edit => onKeyDown.filter(event => event.key == "Escape" && edit.choice.now().nonEmpty)
        .preventDefault.stopPropagation --> (_ => edit.choice.set(None))),
      content)

  /** Places a field at `pos` of a drawing of this size. */
  def place(pos: Point[Double], width: Double, height: Double): Modifier[HtmlElement] =
    styleAttr := s"--x: ${100 * pos.x / width}%; --y: ${100 * pos.y / height}%"

  /** The line of a connection, the stronger from 0 to 1 the thicker and more opaque. */
  def line(start: Point[Double], end: Point[Double], weight: Double, strength: Double, extra: String = ""): SvgElement =
    svg.line(svg.cls := s"network-edge--${sign(weight)} $extra",
      svg.x1 := start.x.toString, svg.y1 := start.y.toString, svg.x2 := end.x.toString, svg.y2 := end.y.toString,
      svg.opacity := (0.1 + 0.9 * strength).toString, svg.strokeWidth := (1 + 1.5 * strength).toString)

  /** Makes a neuron called `name` a button that makes `choice`. */
  def choosable(target: Var[Option[NetworkChoice]], choice: NetworkChoice, name: Signal[String]): Modifier[SvgElement] = Seq[Modifier[SvgElement]](
    svg.cls := "network-neuron--choice", svg.svgAttr("tabindex", StringAsIsCodec, None) := "0", svg.role := "button",
    svg.cls("network-neuron--chosen") <-- target.signal.map(_.contains(choice)),
    svg.svgAttr("aria-pressed", StringAsIsCodec, None) <-- target.signal.map(_.contains(choice).toString),
    svg.svgAttr("aria-label", StringAsIsCodec, None) <-- name,
    onClick.stopPropagation --> (_ => target.set(Some(choice))),
    onKeyDown.filter(event => event.key == "Enter" || event.key == " ").preventDefault --> (_ => target.set(Some(choice))))

  /** The drawing of `interaction`'s network: of thresholds ([[ThresholdNetworkDrawing]]), else as NetVisard draws it. */
  def of(fullInfo: FullInfo, interaction: NetworkTrainingInteraction, network: Signal[NeuralNetwork], values: Signal[Option[Seq[Seq[Double]]]] = Val(None),
      classes: Signal[Seq[String]] = Val(Nil), editing: Option[Editing] = None): HtmlElement =
    if interaction.thresholds then ThresholdNetworkDrawing(fullInfo, interaction.dataset, network, values, classes, editing).element
    else NetworkDrawing(fullInfo, network, values, classes, editing).element

  private def sign(value: Double): String = if value < 0 then "negative" else "positive"

  private def label(fullInfo: FullInfo, id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

  /** A weight as the drawing names it. */
  private def shown(weight: Double): String = f"$weight%.3f".replace('-', '−')

  /** What a neuron (its layer and place in it) of a network with these layers is called. */
  def names(fullInfo: FullInfo): Signal[(Seq[Int], Int, Int) => String] =
    Signal.combine(label(fullInfo, InteractionEditorLabel.NetworkEditor("Input")), label(fullInfo, InteractionEditorLabel.NetworkEditor("Layer")),
      label(fullInfo, InteractionEditorLabel.NetworkEditor("Output")),
      label(fullInfo, InteractionEditorLabel.NetworkEditor("Bias"))).map((input, layerName, output, bias) => (layers, layer, neuron) =>
      if NetworkLayout(layers).isBias(layer, neuron) then bias
      else if layer == 0 then input.filledIn(Seq((neuron + 1).toString))
      else if layer == layers.size - 1 then output.filledIn(Seq((neuron + 1).toString))
      else layerName.filledIn(Seq(layer.toString, (neuron + 1).toString)))
}
