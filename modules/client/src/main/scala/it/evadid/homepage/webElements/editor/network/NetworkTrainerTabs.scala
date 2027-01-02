package it.evadid.homepage.webElements.editor.network

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.state.Loadable
import it.evadid.core.util.browser.BrowserFiles
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{FileChoice, HtmlTabElement, UiIcon}
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.homepage.webElements.editor.controls.SideTabControls
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.network.*
import org.scalajs.dom

import java.nio.charset.StandardCharsets.UTF_8
import scala.concurrent.ExecutionContext
import scala.util.{Random, Success}

/** The network trainer's side tabs, the same in every mode: how the network is built, which images it works with
  * (`data`), and its file as NetVisard reads and writes it ([[NetVisardFormat]]).
  */
final class NetworkTrainerTabs(fullInfo: FullInfo, interaction: NetworkTrainingInteraction, answer: Var[NetworkAnswer], data: NetworkTrainerData, reset: AnswerReset) {

  import NetworkTrainerData.Source
  import NetworkTrainerTabs.*

  private given ExecutionContext = ExecutionContext.global

  private def t(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

  def all: Seq[HtmlTabElement[Any]] = Seq(
    HtmlTabElement.of("network-structure", UiIcon.Outline, t(InteractionEditorLabel.NetworkEditor("TabNetwork")), () => structure),
    HtmlTabElement.of("network-dataset", UiIcon.Image, t(InteractionEditorLabel.NetworkEditor("TabDataset")), () => dataset),
    HtmlTabElement.of("network-file", UiIcon.Source, t(InteractionEditorLabel.NetworkEditor("TabFile")), () => file))

  private def structure: Element = {
    def hiddenLayers(network: NeuralNetwork) = network.layers.drop(1).dropRight(1).mkString(", ")

    val hidden = Var(hiddenLayers(answer.now().network))
    val images = data.images.map(_.toOption)

    def renew(): Unit = for (set <- data.images.now().toOption; layers <- NeuralNetwork.readHiddenLayers(hidden.now()))
      answer.update(current => NetworkAnswer(NeuralNetwork.untrained(set.pixels +: layers :+ set.labels.size, current.network.activation, Random.nextLong()), 0))

    SideTabControls.panel(
      SideTabControls.card(fullInfo, InteractionEditorLabel.NetworkEditor("Structure"),
        answer.signal.map(current => hiddenLayers(current.network)).distinct.changes --> hidden.writer,
        SideTabControls.fields(
          t(InteractionEditorLabel.NetworkEditor("HiddenLayers")) -> input(typ := "text", placeholder := "8, 4", controlled(value <-- hidden.signal, onInput.mapToValue --> hidden.writer),
            aria.invalid <-- hidden.signal.map(NeuralNetwork.readHiddenLayers(_).isEmpty.toString))),
        p(text <-- fullInfo.signals.textSignal(InteractionEditorLabel.NetworkEditor("HiddenLayersHint"),
          Seq(NeuralNetwork.maxHiddenLayers.toString, NeuralNetwork.maxHiddenNeurons.toString))),
        SideTabControls.tools(SideTabControls.iconButton(UiIcon.Reset, t(InteractionEditorLabel.NetworkEditor("NewNetwork")),
          disabled <-- hidden.signal.combineWith(images).map((typed, set) => NeuralNetwork.readHiddenLayers(typed).isEmpty || set.isEmpty), onClick --> (_ => renew()))),
        Option.when(interaction.activations.size > 1)(SideTabControls.fields(t(InteractionEditorLabel.NetworkEditor("Activation")) -> SideTabControls.Choices.named[Activation](interaction.activations,
          option => t(activationName(option)), answer.signal.map(_.network.activation),
          option => answer.update(current => current.copy(network = current.network.copy(activation = option))))))),
      Option.when(interaction.trains)(SideTabControls.card(fullInfo, InteractionEditorLabel.NetworkEditor("Progress"),
        p(text <-- fullInfo.signals.textSignal(InteractionEditorLabel.NetworkEditor("Trained"), answer.signal.map(current => Seq(current.trainedImages.toString)))),
        SideTabControls.tools(reset.button(t(InteractionEditorLabel.Editor("Reset")))))))
  }

  private def sourceName(source: Source): Signal[String] = source match {
    case Source.BuiltIn(option) => t(datasetName(option))
    case Source.Uploaded(name, _) => Val(name)
  }

  private def dataset: Element = {
    val invalid = Var(false)

    def upload(chosen: dom.File): Unit = BrowserFiles.bytes(chosen).flatMap(NetworkImages.load).onComplete {
      case Success(Right(images)) => data.source.set(Source.Uploaded(chosen.name, images))
      case _ => invalid.set(true)
    }

    val choice = FileChoice(".zip,application/zip", multiple = false, _.headOption.foreach(upload), hidden = true)
    SideTabControls.panel(
      SideTabControls.card(fullInfo, InteractionEditorLabel.NetworkEditor("TabDataset"),
        data.source.signal.changes --> (_ => invalid.set(false)),
        if data.free then SideTabControls.fields(t(InteractionEditorLabel.NetworkEditor("BuiltIn")) -> SideTabControls.Choices.named[Source](
          data.offered.map(Source.BuiltIn(_)), sourceName, data.source.signal, data.source.set).copy(layout = SideTabControls.stacked))
        else p(text <-- data.source.signal.flatMapSwitch(sourceName)),
        p(text <-- data.images.combineWith(t(InteractionEditorLabel.NetworkEditor("DatasetInfo"))).map((found, template) => found.toOption.fold("")(set =>
          template.filledIn(Seq(set.training.size.toString, set.test.size.toString, set.labels.mkString(", ")))))),
        imagesStatus),
      Option.when(data.free)(SideTabControls.card(fullInfo, InteractionEditorLabel.NetworkEditor("OwnDataset"),
        p(text <-- t(InteractionEditorLabel.NetworkEditor("OwnDatasetHint"))),
        SideTabControls.tools(choice.input, SideTabControls.iconButton(UiIcon.Upload, t(InteractionEditorLabel.NetworkEditor("OwnDatasetUpload")), onClick --> (_ => choice.open()))),
        p(child.text <-- data.source.signal.map {
          case Source.Uploaded(name, _) => name
          case _ => ""
        }),
        problem(invalid.signal, InteractionEditorLabel.NetworkEditor("OwnDatasetInvalid"), NeuralNetwork.maxOuterNeurons))),
      p(text <-- t(InteractionEditorLabel.NetworkEditor("Origin"))))
  }

  /** Why the network cannot work with the images now: they are loading, failed to load, or are made for another network. */
  def imagesStatus: HtmlElement = p(role := "status", cls("side-tab-error") <-- data.images.map(_ != Loadable.Pending),
    child.text <-- data.images.combineWith(answer.signal.map(_.network).distinct, t(InteractionEditorLabel.NetworkEditor("DatasetLoading")), t(InteractionEditorLabel.NetworkEditor("DatasetFailed")),
      t(InteractionEditorLabel.NetworkEditor("DatasetMisfit"))).map {
      case (Loadable.Pending, _, loading, _, _) => loading
      case (_: Loadable.Failed, _, _, failed, _) => failed
      case (Loadable.Ready(set), current, _, _, template) =>
        if set.fits(current) then ""
        else template.filledIn(Seq(set.pixels.toString, set.labels.size.toString))
    })

  private def file: Element = {
    val invalid = Var(false)

    // The images' size tells whether the file's input layer holds the bias.
    def open(chosen: dom.File): Unit = data.images.now().toOption.foreach(images =>
      BrowserFiles.bytes(chosen).map(bytes => NetVisardFormat.read(String(bytes, UTF_8), Some(images.pixels))).onComplete {
        case Success(Right(read)) if interaction.accepts(read.network) =>
          invalid.set(false)
          answer.set(read)
        case _ => invalid.set(true)
      })

    val choice = FileChoice(".txt,text/plain", multiple = false, _.headOption.foreach(open), hidden = true)
    SideTabControls.panel(SideTabControls.card(fullInfo, InteractionEditorLabel.NetworkEditor("File"),
      p(text <-- t(if interaction.thresholds then InteractionEditorLabel.NetworkEditor("FileHintThresholds") else InteractionEditorLabel.NetworkEditor("FileHint"))),
      SideTabControls.tools(choice.input,
        SideTabControls.iconButton(UiIcon.Download, t(InteractionEditorLabel.NetworkEditor("FileDownload")),
          onClick --> (_ => fullInfo.contentControl.downloadToDisc.downloadFile(fileName, NetVisardFormat.write(answer.now())))),
        SideTabControls.iconButton(UiIcon.Upload, t(InteractionEditorLabel.NetworkEditor("FileUpload")),
          disabled <-- data.images.map(_.toOption.isEmpty), onClick --> (_ => choice.open()))),
      problem(invalid.signal, InteractionEditorLabel.NetworkEditor("FileInvalid"), NeuralNetwork.maxHiddenLayers, NeuralNetwork.maxHiddenNeurons)))
  }

  /** The message that an uploaded file cannot be used, while `shown`. */
  private def problem(shown: Signal[Boolean], message: LanguageMapContentId, limits: Int*): HtmlElement =
    p(role := "alert", cls := "side-tab-error", child.text <-- shown.combineWith(fullInfo.signals.textSignal(message, limits.map(_.toString)))
      .map((visible, text) => if visible then text else ""))
}

object NetworkTrainerTabs {
  private val fileName = "network.txt"

  private def activationName(activation: Activation): LanguageMapContentId = activation match {
    case Activation.Tanh => InteractionEditorLabel.NetworkEditor("ActivationTanh")
    case Activation.ReLU => InteractionEditorLabel.NetworkEditor("ActivationRelu")
    case Activation.Logistic => InteractionEditorLabel.NetworkEditor("ActivationLogistic")
    case Activation.Threshold => InteractionEditorLabel.NetworkEditor("Threshold")
  }

  private def datasetName(dataset: NetworkDataset): LanguageMapContentId = dataset match {
    case NetworkDataset.Grayscale2x2 => InteractionEditorLabel.NetworkEditor("DatasetGrayscale")
    case NetworkDataset.Flags3x3 => InteractionEditorLabel.NetworkEditor("DatasetSmallFlags")
    case NetworkDataset.Flags6x6 => InteractionEditorLabel.NetworkEditor("DatasetFlags")
    case NetworkDataset.Flags6x6Noise => InteractionEditorLabel.NetworkEditor("DatasetNoisyFlags")
    case NetworkDataset.Digits3x5 => InteractionEditorLabel.NetworkEditor("DatasetDigits")
  }
}
