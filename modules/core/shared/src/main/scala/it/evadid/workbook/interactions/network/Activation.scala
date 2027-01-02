package it.evadid.workbook.interactions.network

import upickle.default.ReadWriter
import upickle.implicits.key

/** A neuron's activation function, as NetVisard offers them and, besides, the threshold of a binary neuron: applied to the weighted sum of its inputs. `low` is the
  * output a wrong class aims for in training (the right one aims for 1); `netVisardNumber` names it in NetVisard's files.
  */
enum Activation(val netVisardNumber: Int, val low: Double) derives ReadWriter {
  @key("tanh") case Tanh extends Activation(0, -1)
  @key("relu") case ReLU extends Activation(1, 0)
  @key("logistic") case Logistic extends Activation(2, 0)
  /** Active (1) once the weighted sum reaches the threshold, which is the bias's weight with the other sign, else 0.
    * NetVisard has no number for it.
    */
  @key("threshold") case Threshold extends Activation(3, 0)

  /** Whether backpropagation can train neurons with it: a threshold's output does not change with small steps. */
  def trainable: Boolean = this != Threshold

  def apply(sum: Double): Double = this match {
    case Tanh => math.tanh(sum)
    case ReLU => math.max(0, sum)
    case Logistic => 1 / (1 + math.exp(-sum))
    // The tolerance keeps sums of decimal weights that reach the threshold on paper from missing it.
    case Threshold => if sum >= -1e-9 then 1 else 0
  }

  /** The derivative at the weighted sum `sum`, given the output `output` = this(`sum`). NetVisard evaluated the
    * derivative at the output instead of the sum, which bends each step's size (not its direction) for tanh and the
    * logistic function; this is the correct one.
    */
  def derivative(sum: Double, output: Double): Double = this match {
    case Tanh => 1 - output * output
    case ReLU => if sum > 0 then 1 else 0
    case Logistic => output * (1 - output)
    case Threshold => 0
  }
}

object Activation {
  def ofNetVisard(number: Int): Option[Activation] = values.find(_.netVisardNumber == number)
}
