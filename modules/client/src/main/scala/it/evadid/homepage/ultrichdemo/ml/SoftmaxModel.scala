package it.evadid.homepage.ultrichdemo.ml

import scala.scalajs.js
import scala.util.control.NonFatal

/**
  * Multiclass linear model: logits = W x + b, probs = softmax(logits)
  *
  * Intended to be trained offline and shipped as JSON.
  */
final case class SoftmaxModel(
    labels: Vector[String],
    featureIndex: Map[String, Int],
    weights: Array[Array[Double]],
    bias: Array[Double],
    mean: Option[Array[Double]] = None,
    std: Option[Array[Double]] = None
) {

  def numClasses: Int = labels.length

  def numFeatures: Int =
    if weights.nonEmpty then weights(0).length
    else featureIndex.valuesIterator.maxOption.map(_ + 1).getOrElse(0)

  /** The feature vector, standardized with `mean` and `std` when both fit. */
  private def featureVector(features: Map[String, Double]): Vector[Double] = {
    val byIndex = features.flatMap { case (name, value) =>
      featureIndex.get(name).filter(idx => idx >= 0 && idx < numFeatures).map(_ -> value)
    }
    val x = Vector.tabulate(numFeatures)(idx => byIndex.getOrElse(idx, 0.0))
    (mean, std) match {
      case (Some(m), Some(s)) if m.length == x.length && s.length == x.length =>
        x.indices.map(i => (x(i) - m(i)) / (if s(i) == 0.0 then 1.0 else s(i))).toVector
      case _ => x
    }
  }

  def predictProbs(features: Map[String, Double]): Array[Double] = {
    val x = featureVector(features)
    val logits = (0 until numClasses).map(c => bias(c) + x.indices.map(j => weights(c)(j) * x(j)).sum)
    // numerically stable softmax
    val max = logits.maxOption.getOrElse(Double.NegativeInfinity)
    val exps = logits.map(z => math.exp(z - max))
    val sum = exps.sum
    exps.map(e => if sum == 0.0 then 0.0 else e / sum).toArray
  }

  def predictLabel(features: Map[String, Double]): (String, Double) = {
    val p = predictProbs(features)
    val bestIdx = p.indices.maxByOption(p(_)).getOrElse(0)
    (labels(bestIdx), p.lift(bestIdx).getOrElse(Double.NegativeInfinity))
  }

  def topContributors(
      features: Map[String, Double],
      classLabel: String,
      k: Int = 5
  ): Seq[(String, Double)] = {
    val classIdx = labels.indexOf(classLabel)
    if classIdx < 0 || classIdx >= weights.length then return Nil

    val x = featureVector(features)
    val w = weights(classIdx)
    val contrib = featureIndex.iterator.map { case (name, idx) =>
      val v = if idx >= 0 && idx < x.length then x(idx) else 0.0
      (name, w(idx) * v)
    }.toSeq

    contrib.sortBy { case (_, score) => -math.abs(score) }.take(math.max(0, k))
  }
}

object SoftmaxModel {

  /** Parses the JSON format emitted by tools/dev/train_mini_ml.py. */
  def fromJson(jsonText: String): SoftmaxModel = {
    val root = js.JSON.parse(jsonText).asInstanceOf[js.Dynamic]

    def anyToDouble(a: js.Any): Double =
      js.typeOf(a) match
        case "number" => a.asInstanceOf[Double]
        case "string" => a.asInstanceOf[String].toDouble
        case _ => a.toString.toDouble

    def anyToInt(a: js.Any): Int =
      js.typeOf(a) match
        case "number" => a.asInstanceOf[Double].toInt
        case "string" => a.asInstanceOf[String].toInt
        case _ => a.toString.toInt

    def dynArrToStringVec(d: js.Dynamic): Vector[String] =
      d.asInstanceOf[js.Array[js.Any]].map(_.toString).toVector

    def dynArrToDoubleArray(d: js.Dynamic): Array[Double] =
      d.asInstanceOf[js.Array[js.Any]].map { x =>
        anyToDouble(x)
      }.toArray

    val labels = dynArrToStringVec(root.labels)

    val featureIndexObj = root.feature_index.asInstanceOf[js.Dictionary[js.Any]]
    val featureIndex = featureIndexObj.iterator.map { case (k, v) =>
      val i = anyToInt(v)
      (k, i)
    }.toMap

    val weightsDyn = root.weights.asInstanceOf[js.Array[js.Any]]
    val weights = weightsDyn.map { row =>
      dynArrToDoubleArray(row.asInstanceOf[js.Dynamic])
    }.toArray

    val bias = dynArrToDoubleArray(root.bias)

    val standardize =
      try root.standardize
      catch case NonFatal(_) => null

    val meanOpt =
      if standardize == null || js.isUndefined(standardize) then None
      else
        val m = standardize.mean
        if m == null || js.isUndefined(m) then None else Some(dynArrToDoubleArray(m))

    val stdOpt =
      if standardize == null || js.isUndefined(standardize) then None
      else
        val s = standardize.std
        if s == null || js.isUndefined(s) then None else Some(dynArrToDoubleArray(s))

    SoftmaxModel(
      labels = labels,
      featureIndex = featureIndex,
      weights = weights,
      bias = bias,
      mean = meanOpt,
      std = stdOpt
    )
  }
}
