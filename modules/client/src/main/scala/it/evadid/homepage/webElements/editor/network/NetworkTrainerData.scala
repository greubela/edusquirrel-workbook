package it.evadid.homepage.webElements.editor.network

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.state.{Loadable, LoadableSignals}
import it.evadid.homepage.control.model.FullInfo
import it.evadid.workbook.interactions.network.{NetworkDataset, NetworkImages, NetworkTrainingInteraction, NeuralNetwork}

import scala.concurrent.{ExecutionContext, Future}

/** The images the network trainer works with: a task's own data set, or without a goal any built-in set or an uploaded
  * one. The choice is a tool setting of the open editor and is not saved; at first it is the interaction's data set, or
  * where the network was made for other images, the first built-in set it fits.
  */
final class NetworkTrainerData(fullInfo: FullInfo, interaction: NetworkTrainingInteraction, network: NeuralNetwork) {

  import NetworkTrainerData.*

  private given ExecutionContext = ExecutionContext.global

  /** Whether other images may be chosen: a goal is measured on the task's own data set, and a network of thresholds is
    * built for it.
    */
  val free: Boolean = interaction.minimumPercent.isEmpty && !interaction.thresholds

  /** The built-in sets to choose from. */
  val offered: Seq[NetworkDataset] = NetworkDataset.values.toSeq.filter(_.trains)

  val source: Var[Source] = Var(Source.BuiltIn((interaction.dataset +: offered).find(set => free && set.fits(network))
    .getOrElse(interaction.dataset)))

  private val loaded = Var[Loadable[NetworkImages]](Loadable.Pending)

  /** The chosen images, pending until they are loaded. */
  val images: StrictSignal[Loadable[NetworkImages]] = loaded.signal

  /** The images while `current` reads them, and the names of its classes, none without them. */
  def fitting(current: Signal[NeuralNetwork]): Signal[Option[NetworkImages]] =
    images.combineWith(current).map((found, network) => found.toOption.filter(_.fits(network)))
  def classes(current: Signal[NeuralNetwork]): Signal[Seq[String]] = fitting(current).map(_.fold(Nil)(_.labels)).distinct

  /** Loads the chosen images while the network is shown. */
  val binder: Modifier[HtmlElement] = LoadableSignals.latestOf(source.signal) {
    case Source.BuiltIn(dataset) => fullInfo.workbookContextInformation.networkImages(dataset)
    case Source.Uploaded(_, images) => Future.successful(images)
  } --> loaded.writer
}

object NetworkTrainerData {
  enum Source {
    case BuiltIn(dataset: NetworkDataset)
    case Uploaded(name: String, images: NetworkImages)
  }
}
