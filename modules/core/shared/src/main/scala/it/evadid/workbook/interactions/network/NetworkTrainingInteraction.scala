package it.evadid.workbook.interactions.network

import it.evadid.core.util.error.SerializedException
import it.evadid.workbook.abstractions.InteractionFormat.NetworkTrainingInteractionFormat
import it.evadid.workbook.abstractions.{ElementId, WorkbookInteractionElement}
import it.evadid.workbook.serialization.{WorkbookElementFactory, WorkbookElementSerializable}

/** The network trainer, after NetVisard (Daniela Andres, CC BY-NC-SA 4.0): the answer is a network ([[NetworkAnswer]]),
  * changed by editing its weights and layers or by training it on `dataset`'s images. With `minimumAccuracy` (a share
  * from 0 to 1) the network has to classify at least that share of the test images ([[NetworkAccuracyGrader]]); without
  * it the trainer is ungraded. It starts with `initial`, else with an untrained network for the data set. `modes` are
  * what the task offers to do with the network, all of them unless it names fewer.
  */
case class NetworkTrainingInteraction(elementId: ElementId, dataset: NetworkDataset = NetworkDataset.Grayscale2x2,
    initial: Option[NetworkAnswer] = None, minimumAccuracy: Option[Double] = None,
    modes: Seq[NetworkTrainerMode] = NetworkTrainerMode.values.toSeq)
  extends WorkbookInteractionElement[NetworkTrainingInteractionFormat.type] {

  require(minimumAccuracy.forall(share => share > 0 && share <= 1), "The minimum accuracy is a share above 0 and at most 1")
  require(modes.nonEmpty, "The trainer offers at least one mode")
  initial.foreach(answer => validateState(answer))

  /** Whether the task offers training, so that how many images trained the network says something. */
  def trains: Boolean = modes.contains(NetworkTrainerMode.Train)

  override val defaultValue: NetworkAnswer = initial.getOrElse(NetworkAnswer(dataset.newNetwork, 0))
  override lazy val childrenOfThisElement = Nil
  override val gradingElements: Seq[NetworkAccuracyGrader] = minimumAccuracy.map(NetworkAccuracyGrader(dataset, _)).toList

  override val associatedFactory = NetworkTrainingInteraction.factory

  override def validateState(value: NetworkAnswer): Unit =
    require(NeuralNetwork.isValid(value.network), s"A network has at most ${NeuralNetwork.maxHiddenLayers} hidden layers of at most " +
      s"${NeuralNetwork.maxHiddenNeurons} neurons and a weight for each connection")
}

object NetworkTrainingInteraction {

  val factory = new WorkbookElementFactory.SimpleWorkbookElementFactory[NetworkTrainingInteraction] {
    override protected val constructorFieldOrder = List("elementId", "dataset", "initial", "minimumAccuracy", "modes")

    override def finishSerialization(base: WorkbookElementSerializable, e: NetworkTrainingInteraction): WorkbookElementSerializable =
      base.withElementAddedAs("dataset", e.dataset).withElementAddedAs("initial", e.initial).withElementAddedAs("minimumAccuracy", e.minimumAccuracy)
        .withElementAddedAs("modes", e.modes)

    override def finishDeserialization(e: WorkbookElementSerializable): Either[SerializedException, NetworkTrainingInteraction] =
      for {
        dataset <- e.getElementAs[NetworkDataset]("dataset")
        initial <- e.getElementAs[Option[NetworkAnswer]]("initial")
        minimumAccuracy <- e.getElementAs[Option[Double]]("minimumAccuracy")
        modes <- e.getElementAs[Seq[NetworkTrainerMode]]("modes")
      } yield NetworkTrainingInteraction(e.elementId, dataset, initial, minimumAccuracy, modes)
  }
}
