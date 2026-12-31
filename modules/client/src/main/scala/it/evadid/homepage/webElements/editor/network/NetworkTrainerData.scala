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

  /** Whether other images may be chosen: a goal is measured on the task's own data set. */
  val free: Boolean = interaction.minimumAccuracy.isEmpty

  val source: Var[Source] = Var(Source.BuiltIn((interaction.dataset +: NetworkDataset.values.toSeq).find(set => free && set.fits(network))
    .getOrElse(interaction.dataset)))

  private val loaded = Var[Loadable[NetworkImages]](Loadable.Pending)

  /** The chosen images, pending until they are loaded. */
  val images: StrictSignal[Loadable[NetworkImages]] = loaded.signal

  /** Loads the chosen images while the editor is shown. */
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
