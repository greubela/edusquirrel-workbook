package it.evadid.workbook.interactions.network

import it.evadid.core.datastructures.geometry.Point
import it.evadid.workbook.interactions.network.NeuralNetwork.Connection

/** Where a drawing of `width` × `height` shows the neurons of a network with these `layers`: a column per layer from
  * the input to the output, each centred, the bias neuron last in every column but the output's. A column with
  * many neurons draws them closer together and smaller, so that it fits.
  */
final case class NetworkLayout(layers: Seq[Int]) {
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

  /** The connection closest to `pos` within `maxDistance`; none on a neuron. */
  def connectionNear(pos: Point[Double], maxDistance: Double): Option[Connection] =
    if layers.indices.exists(layer => (0 until neurons(layer)).exists(neuron => position(layer, neuron).distanceTo(pos) <= radius(layer))) then None
    else layers.indices.init.find(layer => pos.x >= x(layer) && pos.x <= x(layer + 1)).flatMap(connections(_)
      .map(connection => connection -> Point.distanceToSegment(pos, start(connection), end(connection)))
      .filter(_._2 <= maxDistance).minByOption(_._2).map(_._1))
}

object NetworkLayout {
  val width = 760.0
  val height = 400.0

  /** Room around the drawing, and to its right for the classes' names beside the output neurons. */
  private val margin = 20.0
  private val labelWidth = 110.0
  private val maxSpacing = 42.0
  private val maxRadius = 13.0
}
