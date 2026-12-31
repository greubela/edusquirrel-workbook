package it.evadid.workbook.interactions.network

import upickle.default.ReadWriter
import upickle.implicits.key

/** A neuron's activation function, as NetVisard offers them: applied to the weighted sum of its inputs. `low` is the
  * output a wrong class aims for in training (the right one aims for 1); `netVisardNumber` names it in NetVisard's files.
  */
enum Activation(val netVisardNumber: Int, val low: Double) derives ReadWriter {
  @key("tanh") case Tanh extends Activation(0, -1)
  @key("relu") case ReLU extends Activation(1, 0)
  @key("logistic") case Logistic extends Activation(2, 0)

  def apply(sum: Double): Double = this match {
    case Tanh => math.tanh(sum)
    case ReLU => math.max(0, sum)
    case Logistic => 1 / (1 + math.exp(-sum))
  }

  /** The derivative at the weighted sum `sum`, given the output `output` = this(`sum`). NetVisard evaluated the
    * derivative at the output instead of the sum, which bends each step's size (not its direction) for tanh and the
    * logistic function; this is the correct one.
    */
  def derivative(sum: Double, output: Double): Double = this match {
    case Tanh => 1 - output * output
    case ReLU => if sum > 0 then 1 else 0
    case Logistic => output * (1 - output)
  }
}

object Activation {
  def ofNetVisard(number: Int): Option[Activation] = values.find(_.netVisardNumber == number)
}
