package it.evadid.workbook.interactions.network

import it.evadid.core.util.error.SerializedException
import it.evadid.workbook.abstractions.InteractionFormat.NetworkTrainingInteractionFormat
import it.evadid.workbook.abstractions.{ElementId, WorkbookInteractionElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}

/** The network trainer, after NetVisard (Daniela Andres, CC BY-NC-SA 4.0): the answer is a network ([[NetworkAnswer]]),
  * changed by editing its weights and layers or by training it on `dataset`'s images. With `minimumPercent` the network
  * has to classify at least that percentage of the test images ([[NetworkAccuracyGrader]]); without
  * it the trainer is ungraded. It starts with `initial`, else with an untrained network for the data set. `modes` are
  * what the task offers to do with the network, all of them unless it names fewer. A network of thresholds
  * ([[Activation.Threshold]]) is built by hand: its first neurons are connected to pixels of `dataset`'s images or not.
  */
case class NetworkTrainingInteraction(elementId: ElementId, dataset: NetworkDataset = NetworkDataset.Grayscale2x2,
    initial: Option[NetworkAnswer] = None, minimumPercent: Option[Int] = None,
    modes: Seq[NetworkTrainerMode] = NetworkTrainerMode.values.toSeq)
  extends WorkbookInteractionElement[NetworkTrainingInteractionFormat.type] {

  require(minimumPercent.forall(percent => percent >= 1 && percent <= 100), "The minimum is 1 to 100 percent")
  require(modes.nonEmpty, "The trainer offers at least one mode")
  require(!thresholds || !trains, "A network of thresholds cannot be trained")
  initial.foreach(answer => validateState(answer))

  /** Whether the task offers training, so that how many images trained the network says something. */
  def trains: Boolean = modes.contains(NetworkTrainerMode.Train)

  /** Whether the network's neurons have thresholds. This is the task's, so that no answer changes it. */
  def thresholds: Boolean = initial.exists(!_.network.activation.trainable)

  /** The activations an answer's network may have. */
  def activations: Seq[Activation] = Activation.values.toSeq.filter(_.trainable != thresholds)

  /** Whether `network` can be an answer: of valid size, and one of thresholds reads the task's images with weights of 0
    * and 1.
    */
  def accepts(network: NeuralNetwork): Boolean = NeuralNetwork.isValid(network) && activations.contains(network.activation) &&
    (!thresholds || dataset.fits(network) && network.weights.head.init.flatten.forall(weight => weight == 0 || weight == 1))

  override val defaultValue: NetworkAnswer = initial.getOrElse(NetworkAnswer(dataset.newNetwork, 0))
  override lazy val childrenOfThisElement = Nil
  override val gradingElements: Seq[NetworkAccuracyGrader] = minimumPercent.map(NetworkAccuracyGrader(dataset, _)).toList

  override val associatedFactory = NetworkTrainingInteraction.factory

  override def validateState(value: NetworkAnswer): Unit =
    require(accepts(value.network), s"A network has at most ${NeuralNetwork.maxHiddenLayers} hidden layers of at most " +
      s"${NeuralNetwork.maxHiddenNeurons} neurons, a weight for each connection and an activation of its task")
}

object NetworkTrainingInteraction {

  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[NetworkTrainingInteraction] {
    override protected val constructorFieldOrder = List("elementId", "dataset", "initial", "minimumPercent", "modes")

    override def finishSerialization(base: WorkbookElementSerializable, e: NetworkTrainingInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("dataset", e.dataset).withElementAddedAs("initial", e.initial).withElementAddedAs("minimumPercent", e.minimumPercent)
        .withElementAddedAs("modes", e.modes)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, NetworkTrainingInteraction] =
      for {
        dataset <- e.getElementAs[NetworkDataset]("dataset")
        initial <- e.getElementAs[Option[NetworkAnswer]]("initial")
        minimumPercent <- e.getElementAs[Option[Int]]("minimumPercent")
        modes <- e.getElementAs[Seq[NetworkTrainerMode]]("modes")
      } yield NetworkTrainingInteraction(e.elementId, dataset, initial, minimumPercent, modes)
  }
}
