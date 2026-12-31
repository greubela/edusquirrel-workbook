package it.evadid.workbook.interactions.network

import it.evadid.core.util.text.Percent

import scala.util.Random

/** A training step: the network after training on `images` training images in an order drawn from a seed, how many
  * of them it classified correctly just before learning from each (NetVisard's training statistic), and the last
  * image with the class it chose for it.
  */
final case class TrainingStep(network: NeuralNetwork, images: Int, hits: Int, last: Option[(NetworkImage, Int)]) {
  def hitPercent: Int = Percent.roundedDown(hits, images)

  /** Whether the weights grew beyond all numbers, so that [[network]] is of no use. */
  def diverged: Boolean = !NeuralNetwork.isValid(network)
}

/** How many of the training images a training step takes, as NetVisard offers them. */
enum TrainingAmount {
  case Images(number: Int)
  case Half, All

  /** The number of images where a data set has `total` to train with. */
  def of(total: Int): Int = this match {
    case Images(number) => number
    case Half => total / 2
    case All => total
  }
}

/** A test of a network on a data set's test images: the class it chooses for each, in the images' order. Derived from
  * the network whenever it is shown or graded, never stored.
  */
final case class NetworkTest(chosen: Seq[Int], expected: Seq[Int]) {
  def correct: Int = chosen.zip(expected).count(_ == _)
  def total: Int = expected.size
  def percent: Int = Percent.roundedDown(correct, total)
  def accuracy: Double = if total == 0 then 0 else correct.toDouble / total
}

object NetworkRuns {
  /** `network` trained on `count` training images of `images`, taken in an order drawn from `seed` and starting over in
    * a new order when all were used, as NetVisard draws them; the weights are [[NeuralNetwork.rounded]] at the end. A
    * network that does not fit the images stays as it is.
    */
  def train(network: NeuralNetwork, images: NetworkImages, count: Int, learningRate: Double, seed: Long): TrainingStep = {
    val pool = images.training
    if (!images.fits(network) || pool.isEmpty || count <= 0) TrainingStep(network, 0, 0, None)
    else {
      val order = LazyList.from(0).flatMap(round => Random(seed + round).shuffle(pool.indices.toVector)).take(count).map(pool)
      val trained = order.foldLeft(TrainingStep(network, 0, 0, None)) { (step, image) =>
        val input = image.input
        val chosen = step.network.classify(input)
        TrainingStep(step.network.trainedOn(input, images.target(image, network.activation), learningRate), step.images + 1,
          step.hits + (if chosen == image.label then 1 else 0), Some(image -> chosen))
      }
      trained.copy(network = trained.network.rounded)
    }
  }

  /** How `network` classifies every test image of `images`; none for a network that does not fit them. */
  def test(network: NeuralNetwork, images: NetworkImages): Option[NetworkTest] =
    Option.when(images.fits(network))(NetworkTest(images.test.map(image => network.classify(image.input)), images.test.map(_.label)))
}
