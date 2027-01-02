package it.evadid.workbook.interactions.network

import it.evadid.core.datastructures.geometry.{Bounds, Dimension, Point}
import it.evadid.workbook.interactions.network.NeuralNetwork.Connection

/** Where a drawing shows a network of thresholds with these `layers` that reads images of `columns` × `rows` pixels: the
  * image on the left, then a card for each neuron of the first layer, which holds the image again to choose its pixels
  * in, then a column per further layer. It is as large as the fields of the weights into every neuron need. Biases are
  * not drawn, as a neuron names its threshold instead.
  */
final case class ThresholdNetworkLayout(layers: Seq[Int], columns: Int, rows: Int) {
  import ThresholdNetworkLayout.*

  /** The layers drawn as columns of neurons, those behind the cards. */
  def neuronLayers: Range = 2 until layers.size

  private val cardHeight = rows * cardCell + 2 * padding
  private val cardWidth = columns * cardCell + 3 * padding + cardText
  private val cardsX = margin + columns * imageCell + imageDistance

  val width: Double = cardsX + cardWidth + neuronLayers.size * layerDistance + labelWidth
  val height: Double = 2 * margin + Seq(rows * imageCell, layers(1) * (cardHeight + cardGap) - cardGap,
    neuronLayers.map(layers(_) * neuronDistance).maxOption.getOrElse(0.0)).max

  private def centred(index: Int, count: Int, distance: Double): Double = height / 2 + (index - (count - 1) / 2.0) * distance

  private def cells(corner: Point[Double], size: Double): Seq[Bounds[Double]] =
    for (row <- 0 until rows; column <- 0 until columns)
      yield Bounds(Point(corner.x + column * size, corner.y + row * size), Dimension(size, size))

  /** The image's pixels, row by row. */
  val image: Seq[Bounds[Double]] = cells(Point(margin, (height - rows * imageCell) / 2), imageCell)

  def card(neuron: Int): Bounds[Double] =
    Bounds(Point(cardsX, centred(neuron, layers(1), cardHeight + cardGap) - cardHeight / 2), Dimension(cardWidth, cardHeight))

  /** The pixels in the card of `neuron`, row by row. */
  def cardPixels(neuron: Int): Seq[Bounds[Double]] = cells(card(neuron).startPoint + Point(padding, padding), cardCell)

  /** Where the texts of a card start: its name, and below it its threshold, whose field is as wide as [[fieldWidth]]. */
  def cardName(neuron: Int): Point[Double] = card(neuron).startPoint + Point(columns * cardCell + 2 * padding, cardHeight / 2 - 15)
  def cardThreshold(neuron: Int): Point[Double] = cardName(neuron) + Point(0, 30)

  /** Neuron `neuron` of `layer`, one of [[neuronLayers]], and where its threshold stands beside it. */
  def position(layer: Int, neuron: Int): Point[Double] =
    Point(cardsX + cardWidth + (layer - 1) * layerDistance - radius, centred(neuron, layers(layer), neuronDistance))
  def threshold(layer: Int, neuron: Int): Point[Double] = position(layer, neuron) + Point(radius + 8, 0)

  /** The ends of the line from the image to a card. */
  def imageLine(neuron: Int): (Point[Double], Point[Double]) =
    (Point(margin + columns * imageCell, height / 2), Point(cardsX, card(neuron).centerY))

  /** The connections into `layer`, one of [[neuronLayers]]. */
  def connections(layer: Int): Seq[Connection] =
    for (from <- 0 until layers(layer - 1); to <- 0 until layers(layer)) yield Connection(layer - 1, from, to)

  /** The neuron `choice` names; none where it names a weight or a network with these layers lacks the neuron. */
  def chosen(choice: NetworkChoice): Option[NetworkChoice.Neuron] = choice match {
    case neuron @ NetworkChoice.Neuron(layer, index) => Option.when(layer >= 1 && layers.lift(layer).exists(index < _))(neuron)
    case NetworkChoice.Weight(_) => None
  }

  def start(connection: Connection): Point[Double] =
    if connection.layer == 1 then Point(card(connection.from).endX, card(connection.from).centerY) else position(connection.layer, connection.from)

  def end(connection: Connection): Point[Double] = position(connection.layer + 1, connection.to)

  /** Where the field of a connection's weight stands: near its start, where the connections are furthest apart. */
  def field(connection: Connection): Point[Double] = start(connection).between(end(connection), fieldPlace)
}

object ThresholdNetworkLayout {
  val radius = 17.0
  /** The width of a field in the drawing at its smallest (network-trainer.css: 9em at 0.9 pixels a unit). */
  val fieldWidth = 140.0

  private val margin = 20.0
  private val imageCell = 30.0
  private val imageDistance = 70.0
  private val cardCell = 18.0
  private val cardGap = 12.0
  private val cardText = fieldWidth
  private val padding = 10.0
  private val neuronDistance = 46.0
  private val labelWidth = fieldWidth + 20
  private val fieldPlace = 0.35
  /** Far enough for a field between a layer's neurons and the next ones. */
  private val layerDistance = (radius + 6 + fieldWidth / 2) / fieldPlace + radius
}
