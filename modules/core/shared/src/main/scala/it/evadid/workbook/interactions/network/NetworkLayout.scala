package it.evadid.workbook.interactions.network

import it.evadid.core.datastructures.geometry.Point
import it.evadid.workbook.interactions.network.NeuralNetwork.Connection

/** Where a drawing of `width` × `height` shows the neurons of a network with these `layers`: a column per layer from
  * the input to the output, each centred, the bias neuron last in every column but the output's. A column with
  * many neurons draws them closer together and smaller, so that it fits.
  */
final case class NetworkLayout(layers: Seq[Int], width: Double = NetworkLayout.usualWidth, height: Double = NetworkLayout.usualHeight) {
  import NetworkLayout.*

  /** The neurons drawn for `layer`, its bias neuron included. */
  def neurons(layer: Int): Int = if layer == layers.size - 1 then layers(layer) else NeuralNetwork.sources(layers, layer)

  def isBias(layer: Int, neuron: Int): Boolean = layer < layers.size - 1 && neuron == layers(layer)

  private def spacing(layer: Int): Double = math.min(maxSpacing, (height - 2 * margin) / math.max(1, neurons(layer) - 1))

  def radius(layer: Int): Double = math.min(maxRadius, spacing(layer) * 0.4)

  def x(layer: Int): Double = margin + layer * (width - margin - labelWidth) / math.max(1, layers.size - 1)

  def position(layer: Int, neuron: Int): Point[Double] =
    Point(x(layer), height / 2 + (neuron - (neurons(layer) - 1) / 2.0) * spacing(layer))

  def start(connection: Connection): Point[Double] = position(connection.layer, connection.from)

  def end(connection: Connection): Point[Double] = position(connection.layer + 1, connection.to)

  /** The connections from `layer` to the next one. */
  def connections(layer: Int): Seq[Connection] =
    for (from <- 0 until neurons(layer); to <- 0 until layers(layer + 1)) yield Connection(layer, from, to)

  /** The connections into neuron `to` of `layer`, one from each neuron of the layer before. */
  def incoming(layer: Int, to: Int): Seq[Connection] = (0 until neurons(layer - 1)).map(Connection(layer - 1, _, to))

  /** The connections `choice` names; none where a network with these layers lacks it. */
  def chosen(choice: NetworkChoice): Seq[Connection] = choice match {
    case NetworkChoice.Neuron(layer, index) => if layer >= 1 && layers.lift(layer).exists(index < _) then incoming(layer, index) else Nil
    case NetworkChoice.Weight(connection) =>
      if after(connection).contains(connection) then Seq(connection) else Nil
  }

  private def after(connection: Connection): Seq[Connection] =
    if connection.layer >= 0 && connection.layer < layers.size - 1 then connections(connection.layer) else Nil

  /** Where the fields of all weights into one neuron stand, one on each connection in a column near the layer they come
    * from, where the connections are furthest apart. They do not overlap in a layout [[NetworkLayout.withFieldRoom]].
    */
  def fieldColumn(connections: Seq[Connection]): Seq[(Connection, Point[Double])] =
    connections.map(connection => connection -> start(connection).between(end(connection), fieldPlace))

  /** The connection closest to `pos` within `maxDistance`; none on a neuron. */
  def connectionNear(pos: Point[Double], maxDistance: Double): Option[Connection] =
    if layers.indices.exists(layer => (0 until neurons(layer)).exists(neuron => position(layer, neuron).distanceTo(pos) <= radius(layer))) then None
    else layers.indices.init.find(layer => pos.x >= x(layer) && pos.x <= x(layer + 1)).flatMap(connections(_)
      .map(connection => connection -> Point.distanceToSegment(pos, start(connection), end(connection)))
      .filter(_._2 <= maxDistance).minByOption(_._2).map(_._1))
}

object NetworkLayout {
  /** The size of a drawing that fits every network into the same room. */
  private val usualWidth = 760.0
  private val usualHeight = 400.0

  /** Room around the drawing, and to its right for the classes' names beside the output neurons. */
  private val margin = 20.0
  private val labelWidth = 110.0
  private val maxSpacing = 42.0
  private val maxRadius = 13.0
  /** Where on a connection the middle of its field stands, from 0 at its start to 1 at its end. */
  private val fieldPlace = 0.3
  /** The width of a field in the smallest drawing the editor shows (network-trainer.css: 9em at 0.9 pixels a unit). */
  private val fieldWidth = 140.0
  /** The distance between two layers that keeps a field clear of the neurons before it, with a small gap. */
  private val fieldLayerDistance = (maxRadius + 2 + fieldWidth / 2) / fieldPlace

  /** A layout as large as a field on each connection into a neuron needs, at least the usual size: no column draws its
    * neurons closer together.
    */
  def withFieldRoom(layers: Seq[Int]): NetworkLayout = {
    val usual = NetworkLayout(layers)
    NetworkLayout(layers,
      width = math.max(usualWidth, margin + labelWidth + (layers.size - 1) * fieldLayerDistance),
      height = math.max(usualHeight, 2 * margin + (layers.indices.map(usual.neurons).maxOption.getOrElse(1) - 1) * maxSpacing))
  }
}

/** What is chosen in a drawing to change its weights: a neuron behind the input, for all weights into it, or one weight. */
enum NetworkChoice {
  case Neuron(layer: Int, index: Int)
  case Weight(connection: Connection)
}
