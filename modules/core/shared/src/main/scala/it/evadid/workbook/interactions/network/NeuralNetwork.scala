package it.evadid.workbook.interactions.network

import it.evadid.workbook.interactions.network.NeuralNetwork.Connection

import scala.util.Random

/** A fully connected feed-forward network as NetVisard builds it: `layers` neurons per layer from the input (one per
  * pixel) to the output (one per class) and an `activation` for every neuron after the input. Every layer but the
  * output has a bias neuron besides, whose value is always 1. `weights(k)(i)(j)` leads from neuron `i` of layer `k` to
  * neuron `j` of layer `k + 1`; the bias's weights are the last row of `weights(k)`. The answer of a
  * [[NetworkTrainingInteraction]], saved in NetVisard's files ([[NetVisardFormat]]): training and editing make a new
  * network.
  */
final case class NeuralNetwork(layers: Seq[Int], activation: Activation, weights: Seq[Seq[Seq[Double]]]) {

  /** The neurons of layer `k` that feed the next layer: its own and its bias. */
  def sources(k: Int): Int = NeuralNetwork.sources(layers, k)

  def inputs: Int = layers.head
  def outputs: Int = layers.last

  /** Whether this network reads images of `pixels` pixels and names `classes` classes: one input and one output each. */
  def fits(pixels: Int, classes: Int): Boolean = inputs == pixels && outputs == classes

  /** Every neuron's value for `input` (one value per input neuron), layer by layer, without the biases. */
  def values(input: Seq[Double]): Seq[Seq[Double]] = forward(input).map(_._2)

  /** The output layer's values for `input`. */
  def output(input: Seq[Double]): Seq[Double] = forward(input).last._2

  /** The class the network chooses for `input`: the output neuron with the highest value; none where several share it. */
  def classify(input: Seq[Double]): Option[Int] = NeuralNetwork.highest(output(input))

  /** Per layer the weighted sums (none for the input) and the values, without the biases. */
  private def forward(input: Seq[Double]): Seq[(Seq[Double], Seq[Double])] =
    weights.scanLeft((Seq.empty[Double], input)) { case ((_, previous), matrix) =>
      val sources = previous :+ 1.0
      val sums = matrix.head.indices.map(j => sources.indices.iterator.map(i => sources(i) * matrix(i)(j)).sum)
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
      sums.indices.map(j => later.head.indices.iterator.map(l => later.head(l) * weights(k)(j)(l)).sum * activation.derivative(sums(j), values(j))) :: later
    }
    copy(weights = weights.indices.map(k => weights(k).lazyZip(layerValues(k)._2 :+ 1.0).map((row, source) =>
      row.lazyZip(deltas(k)).map((weight, delta) => weight - learningRate * source * delta))))
  }

  /** The threshold of neuron `to` of `layer`: the weight of its bias with the other sign. None where this network lacks it. */
  def threshold(layer: Int, to: Int): Option[Double] = layers.lift(layer - 1).flatMap(bias => weight(Connection(layer - 1, bias, to))).map(NeuralNetwork.negated)

  /** This network with that threshold; unchanged where it lacks the neuron. */
  def withThreshold(layer: Int, to: Int, threshold: Double): NeuralNetwork =
    layers.lift(layer - 1).fold(this)(bias => withWeight(Connection(layer - 1, bias, to), NeuralNetwork.negated(threshold)))

  /** This network with `connection` cut (weight 0), or made with weight 1 where it is cut. */
  def toggled(connection: Connection): NeuralNetwork = withWeight(connection, if weight(connection).contains(0.0) then 1 else 0)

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

  /** The most input and output neurons, so the most pixels and classes of an image. */
  val maxOuterNeurons = 100
  /** The most hidden layers, and neurons in each: a network stays small enough to draw and to train while one waits. */
  val maxHiddenLayers = 4
  val maxHiddenNeurons = 32

  /** The neurons of layer `k` of `layers` that feed the next layer: its own and, last, its bias. */
  def sources(layers: Seq[Int], k: Int): Int = layers(k) + 1

  /** Whether a network may have these layers: an input, up to [[maxHiddenLayers]] hidden ones and an output. */
  def areValid(layers: Seq[Int]): Boolean = layers.size >= 2 && layers.size <= maxHiddenLayers + 2 &&
    Seq(layers.head, layers.last).forall(neurons => neurons >= 1 && neurons <= maxOuterNeurons) &&
    layers.tail.init.forall(neurons => neurons >= 1 && neurons <= maxHiddenNeurons)

  /** The hidden layers a text names, numbers with commas between them; none where they make no network. */
  def readHiddenLayers(text: String): Option[Seq[Int]] = {
    val parts = text.split("[,;\\s]+").toSeq.filter(_.nonEmpty)
    Some(parts.flatMap(_.toIntOption)).filter(layers => layers.size == parts.size && areValid(1 +: layers :+ 1))
  }

  /** Whether `network` has valid layers ([[areValid]]) and one finite weight per connection. */
  def isValid(network: NeuralNetwork): Boolean = {
    import network.{layers, weights}
    areValid(layers) && weights.size == layers.size - 1 && weights.indices.forall(k => weights(k).size == network.sources(k) &&
        weights(k).forall(row => row.size == layers(k + 1) && row.forall(_.isFinite)))
  }

  /** A network of the given shape whose weights are drawn evenly between -1 and 1 from `seed`, as NetVisard starts one. */
  def random(layers: Seq[Int], activation: Activation, seed: Long): NeuralNetwork = {
    val shape = NeuralNetwork(layers, activation, Nil)
    val random = Random(seed)
    shape.copy(weights = (0 until layers.size - 1).map(k => Vector.fill(shape.sources(k), layers(k + 1))(random.nextDouble() * 2 - 1))).rounded
  }

  /** A network of the given shape whose weights are all 0. */
  def withoutWeights(layers: Seq[Int], activation: Activation): NeuralNetwork =
    NeuralNetwork(layers, activation, (0 until layers.size - 1).map(k => Vector.fill(sources(layers, k), layers(k + 1))(0.0)))

  /** A network of the given shape to start from: one to train has [[random]] weights, one of thresholds no connections
    * ([[withoutWeights]]) and thresholds of 1, so that its neurons are inactive.
    */
  def untrained(layers: Seq[Int], activation: Activation, seed: Long): NeuralNetwork =
    if activation.trainable then random(layers, activation, seed)
    else {
      val empty = withoutWeights(layers, activation)
      empty.copy(weights = empty.weights.map(matrix => matrix.init :+ matrix.last.map(_ => -1.0)))
    }

  /** The index of the highest of `values`; none where several share it, or where training that diverged left no numbers. */
  def highest(values: Seq[Double]): Option[Int] =
    Option.when(!values.exists(_.isNaN))(values).flatMap(_.maxOption).map(highest => values.indices.filter(values(_) == highest))
      .collect { case Seq(only) => only }

  /** `value` with the other sign, a 0 always without one. */
  private def negated(value: Double): Double = 0.0 - value

  private def round(weight: Double): Double =
    if weight == 0 || !weight.isFinite then weight else BigDecimal(weight).round(new java.math.MathContext(6)).toDouble
}
