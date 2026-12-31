package it.evadid.workbook.interactions.network

import it.evadid.workbook.interactions.network.NeuralNetwork.Connection
import upickle.default.ReadWriter

/** A fully connected feed-forward network as NetVisard builds it: `layers` neurons per layer from the input (one per
  * pixel) to the output (one per class) and an `activation` for every neuron after the input. Every layer but the
  * output has a bias neuron besides, whose value is always 1. `weights(k)(i)(j)` leads from neuron `i` of layer `k` to
  * neuron `j` of layer `k + 1`; the bias's weights are the last row of `weights(k)`. The answer of a
  * [[NetworkTrainingInteraction]], saved in NetVisard's files ([[NetVisardFormat]]): training and editing make a new
  * network.
  */
final case class NeuralNetwork(layers: Seq[Int], activation: Activation, weights: Seq[Seq[Seq[Double]]]) {

  /** The neurons of layer `k` that feed the next layer: its own and its bias. */
  def sources(k: Int): Int = layers(k) + 1

  def inputs: Int = layers.head
  def outputs: Int = layers.last

  /** Every neuron's value for `input` (one value per input neuron), layer by layer, without the biases. */
  def values(input: Seq[Double]): Seq[Seq[Double]] = forward(input).map(_._2)

  /** The output layer's values for `input`. */
  def output(input: Seq[Double]): Seq[Double] = forward(input).last._2

  /** The class the network chooses for `input`: the output neuron with the highest value (the first of equal ones). */
  def classify(input: Seq[Double]): Int = NeuralNetwork.highest(output(input))

  /** Per layer the weighted sums (none for the input) and the values, without the biases. */
  private def forward(input: Seq[Double]): Seq[(Seq[Double], Seq[Double])] =
    weights.scanLeft((Seq.empty[Double], input)) { case ((_, previous), matrix) =>
      val sources = previous :+ 1.0
      val sums = matrix.head.indices.map(j => sources.indices.map(i => sources(i) * matrix(i)(j)).sum)
      (sums, sums.map(activation(_)))
    }

  /** This network after one step of backpropagation on `input` towards `target` (one value per output neuron) with the
    * quadratic error, every weight moving by `learningRate` times its share of the error, as in NetVisard.
    */
  def trainedOn(input: Seq[Double], target: Seq[Double], learningRate: Double): NeuralNetwork = {
    val layerValues = forward(input)
    val last = layerValues.last
    val outputDeltas = last._2.indices.map(j => (last._2(j) - target(j)) * activation.derivative(last._1(j), last._2(j)))
    // The deltas of layers 1 to the output, computed backwards from the output's.
    val deltas = (layers.size - 2 until 0 by -1).foldLeft(List[Seq[Double]](outputDeltas)) { (later, k) =>
      val (sums, values) = layerValues(k)
      sums.indices.map(j => later.head.indices.map(l => later.head(l) * weights(k)(j)(l)).sum * activation.derivative(sums(j), values(j))) :: later
    }
    copy(weights = weights.indices.map(k => weights(k).indices.map(i => weights(k)(i).indices.map(j =>
      weights(k)(i)(j) - learningRate * (layerValues(k)._2 :+ 1.0)(i) * deltas(k)(j)))))
  }

  /** The weight of `connection`; none where this network does not have it. */
  def weight(connection: Connection): Option[Double] =
    weights.lift(connection.layer).flatMap(_.lift(connection.from)).flatMap(_.lift(connection.to))

  /** This network with the weight of `connection` set to `weight`; unchanged where it does not have it. */
  def withWeight(connection: Connection, weight: Double): NeuralNetwork = if this.weight(connection).isEmpty then this else {
    import connection.{from, layer, to}
    copy(weights = weights.updated(layer, weights(layer).updated(from, weights(layer)(from).updated(to, weight))))
  }

  /** The weights rounded to six significant digits, as an answer stores them: far finer than training needs, and the
    * history keeps a whole network per step.
    */
  def rounded: NeuralNetwork = copy(weights = weights.map(_.map(_.map(NeuralNetwork.round))))
}

object NeuralNetwork {
  /** The connection from neuron `from` of `layer` (its bias neuron last) to neuron `to` of the next layer, as
    * [[NeuralNetwork.weights]] orders them.
    */
  final case class Connection(layer: Int, from: Int, to: Int)

  val maxLayers = 6
  val maxNeuronsPerLayer = 100

  /** Whether `network` has a consistent shape: two to [[maxLayers]] layers of 1 to [[maxNeuronsPerLayer]] neurons and
    * one finite weight per connection.
    */
  def isValid(network: NeuralNetwork): Boolean = {
    import network.{layers, weights}
    layers.size >= 2 && layers.size <= maxLayers && layers.forall(n => n >= 1 && n <= maxNeuronsPerLayer) &&
      weights.size == layers.size - 1 && weights.indices.forall(k => weights(k).size == network.sources(k) &&
        weights(k).forall(row => row.size == layers(k + 1) && row.forall(_.isFinite)))
  }

  /** A network of the given shape whose weights are drawn evenly between -1 and 1 from `seed`, as NetVisard starts one. */
  def random(layers: Seq[Int], activation: Activation, seed: Long): NeuralNetwork = {
    val shape = NeuralNetwork(layers, activation, Nil)
    val sizes = (0 until layers.size - 1).map(k => shape.sources(k) * layers(k + 1))
    val draws = Seeded(seed).doubles.take(sizes.sum).map(_ * 2 - 1).toVector
    val starts = sizes.scanLeft(0)(_ + _)
    shape.copy(weights = sizes.indices.map(k => draws.slice(starts(k), starts(k + 1)).grouped(layers(k + 1)).toSeq)).rounded
  }

  /** The index of the highest of `values` (the first of equal ones); 0 for none. */
  def highest(values: Seq[Double]): Int = values.indices.foldLeft(0)((best, i) => if values(i) > values(best) then i else best)

  private def round(weight: Double): Double =
    if weight == 0 || !weight.isFinite then weight else BigDecimal(weight).round(new java.math.MathContext(6)).toDouble
}

/** Reproducible pseudo-random numbers from a seed (a linear congruential generator as `java.util.Random` uses), as an
  * immutable stream: training draws its images' order from it, a new network its weights.
  */
final case class Seeded(seed: Long) {
  private def next(state: Long): Long = (state * 0x5DEECE66DL + 0xBL) & ((1L << 48) - 1)

  /** Evenly distributed numbers in [0, 1). */
  def doubles: LazyList[Double] = LazyList.iterate(next(seed ^ 0x5DEECE66DL))(next).map(state => (state >>> 22).toDouble / (1L << 26))

  /** The numbers 0 until `size` in an order drawn from the seed (Fisher–Yates). */
  def permutation(size: Int): Vector[Int] =
    doubles.take(math.max(size - 1, 0)).zipWithIndex.foldLeft((0 until size).toVector) { case (order, (draw, step)) =>
      val i = size - 1 - step
      val j = (draw * (i + 1)).toInt
      order.updated(i, order(j)).updated(j, order(i))
    }
}
