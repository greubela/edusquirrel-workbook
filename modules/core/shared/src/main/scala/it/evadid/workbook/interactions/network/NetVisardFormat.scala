package it.evadid.workbook.interactions.network

import upickle.default.{ReadWriter, readwriter}

/** NetVisard's text files of a network, the one format of the network trainer's answers, imports and exports: the
  * activation's number, a learning rate (read past, written as [[learningRate]]), the layers (`5;16;8;3;`),
  * then per layer its weights row by row, each value followed by `;`, and last how many images it was trained with (NetVisard reads the last line for it; older files
  * leave it out). NetVisard has biases only in the input: an input layer with one neuron more than the image has pixels
  * feeds that neuron a constant 1. The other layers' biases follow the weights here as one more line each, their weights
  * to the next layer, which NetVisard's own loading does not read. A bias a file leaves out has weights 0.
  */
object NetVisardFormat {
  /** What the second line always says: NetVisard's parser expects a learning rate there, which is a setting of the
    * trainer, not part of the network; NetVisard starts with this one.
    */
  val learningRate = "0.1"

  /** The answer a file holds; why it holds none. `pixels` is the images' size, which tells whether the input layer
    * holds the bias; without it the input layer holds it, as every file written here.
    */
  def read(text: String, pixels: Option[Int] = None): Either[String, NetworkAnswer] = {
    val all = text.linesIterator.map(_.trim).toVector.reverse.dropWhile(_.isEmpty).reverse
    val trainedImages = all.lastOption.filter(_.length > 0).filterNot(_.contains(';')).flatMap(_.toIntOption)
    val lines = if trainedImages.isDefined && all.size > 3 then all.init else all
    def numbers(line: Int): Option[Seq[Double]] =
      lines.lift(line).map(_.split(";").toSeq.map(_.trim).filter(_.nonEmpty).flatMap(_.toDoubleOption))
    def matrix(line: Int, rows: Int, columns: Int): Either[String, Seq[Seq[Double]]] =
      numbers(line).filter(_.size == rows * columns).map(_.grouped(columns).toSeq)
        .toRight(s"Line ${line + 1} does not hold $rows × $columns weights")
    for {
      activation <- lines.headOption.flatMap(_.toIntOption).flatMap(Activation.ofNetVisard).toRight("The first line names no activation function")
      sizes <- lines.lift(2).map(_.split(";").toSeq.map(_.trim).filter(_.nonEmpty).map(_.toIntOption.filter(_ > 0)))
        .filter(_.size >= 2).filterNot(_.contains(None)).map(_.flatten)
        .toRight("The third line names no layers")
      inputBias <- pixels.fold(Right(true))(count => sizes.head - count match {
        case 0 => Right(false)
        case 1 => Right(true)
        case _ => Left(s"The network has ${sizes.head} input neurons, the images have $count pixels")
      })
      layers = (sizes.head - (if inputBias then 1 else 0)) +: sizes.tail
      inputWeights <- matrix(3, sizes.head, sizes(1))
      laterWeights <- sequence((1 until sizes.size - 1).map(k => matrix(3 + k, sizes(k), sizes(k + 1))))
      biasLine = 3 + sizes.size - 1
      laterBiases <- sequence((1 until sizes.size - 1).map(k =>
        if lines.lift(biasLine + k - 1).forall(_.isEmpty) then Right(Seq(Seq.fill(sizes(k + 1))(0.0)))
        else matrix(biasLine + k - 1, 1, sizes(k + 1))))
      first = if inputBias then inputWeights else inputWeights :+ Seq.fill(sizes(1))(0.0)
      network = NeuralNetwork(layers, activation, first +: laterWeights.zip(laterBiases).map(_ ++ _))
      valid <- Either.cond(NeuralNetwork.isValid(network), network, "The network does not fit the network trainer")
    } yield NetworkAnswer(valid, trainedImages.getOrElse(0))
  }

  /** `answer` as a file. */
  def write(answer: NetworkAnswer): String = {
    import answer.network
    def line(values: Seq[Double]) = values.map(_.toString + ";").mkString
    val sizes = network.sources(0) +: network.layers.tail
    (Seq(network.activation.netVisardNumber.toString, learningRate, sizes.map(_.toString + ";").mkString,
      line(network.weights.head.flatten)) ++ network.weights.tail.map(matrix => line(matrix.init.flatten)) ++
      network.weights.tail.map(matrix => line(matrix.last)) :+ answer.trainedImages.toString).mkString("\n")
  }

  private def sequence[A](results: Seq[Either[String, A]]): Either[String, Seq[A]] =
    results.foldLeft[Either[String, Seq[A]]](Right(Nil))((done, next) => done.flatMap(values => next.map(values :+ _)))
}

/** The network trainer's answer, as a NetVisard file holds it ([[NetVisardFormat]]): the network and how many images it
  * was trained with. The history keeps it as that file's text.
  */
final case class NetworkAnswer(network: NeuralNetwork, trainedImages: Int) {
  /** The answer after a training step ([[NetworkRuns.train]]). */
  def after(step: TrainingStep): NetworkAnswer = NetworkAnswer(step.network, trainedImages + step.images)
}

object NetworkAnswer {
  given ReadWriter[NetworkAnswer] = readwriter[String].bimap[NetworkAnswer](NetVisardFormat.write,
    text => NetVisardFormat.read(text).fold(problem => throw new IllegalArgumentException(problem), identity))
}
