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
import scala.util.{Failure, Random, Success}

/** The network trainer's side tabs, the same in every mode: how the network is built, which images it works with
  * (`data`), and its file as NetVisard reads and writes it ([[NetVisardFormat]]).
  */
final class NetworkTrainerTabs(fullInfo: FullInfo, answer: Var[NetworkAnswer], data: NetworkTrainerData, reset: AnswerReset) {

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

    def renew(): Unit = for (set <- data.images.now().toOption; layers <- readLayers(hidden.now()))
      answer.update(current => NetworkAnswer(NeuralNetwork.random(set.pixels +: layers :+ set.labels.size, current.network.activation, Random.nextLong()), 0))

    SideTabControls.panel(
      SideTabControls.card(fullInfo, InteractionEditorLabel.NetworkEditor("Structure"),
        answer.signal.map(current => hiddenLayers(current.network)).distinct.changes --> hidden.writer,
        SideTabControls.fields(
          t(InteractionEditorLabel.NetworkEditor("HiddenLayers")) -> input(typ := "text", placeholder := "8, 4", controlled(value <-- hidden.signal, onInput.mapToValue --> hidden.writer),
            aria.invalid <-- hidden.signal.map(readLayers(_).isEmpty.toString))),
        p(text <-- fullInfo.signals.textSignal(InteractionEditorLabel.NetworkEditor("HiddenLayersHint"),
          Seq((NeuralNetwork.maxLayers - 2).toString, NeuralNetwork.maxNeuronsPerLayer.toString))),
        SideTabControls.tools(SideTabControls.iconButton(UiIcon.Reset, t(InteractionEditorLabel.NetworkEditor("NewNetwork")),
          disabled <-- hidden.signal.combineWith(images).map((typed, set) => readLayers(typed).isEmpty || set.isEmpty), onClick --> (_ => renew())))),
      SideTabControls.card(fullInfo, InteractionEditorLabel.NetworkEditor("Activation"), SideTabControls.tools(role := "group", aria.label <-- t(InteractionEditorLabel.NetworkEditor("Activation")),
        Activation.values.toSeq.map(option => button(typ := "button", text <-- t(activationName(option)),
          aria.pressed <-- answer.signal.map(current => (current.network.activation == option).toString),
          onClick --> (_ => answer.update(current => current.copy(network = current.network.copy(activation = option)))))))),
      SideTabControls.card(fullInfo, InteractionEditorLabel.NetworkEditor("Progress"),
        p(text <-- fullInfo.signals.textSignal(InteractionEditorLabel.NetworkEditor("Trained"), answer.signal.map(current => Seq(current.trainedImages.toString)))),
        SideTabControls.tools(reset.button(t(InteractionEditorLabel.NetworkEditor("Reset"))))))
  }

  private def dataset: Element = {
    val problem = Var(Option.empty[String])

    def upload(chosen: dom.File): Unit = BrowserFiles.bytes(chosen).flatMap(NetworkImages.load).onComplete {
      case Success(Right(images)) =>
        problem.set(None)
        data.source.set(Source.Uploaded(chosen.name, images))
      case Success(Left(reason)) => problem.set(Some(reason))
      case Failure(error) => problem.set(Some(error.getMessage))
    }

    val choice = FileChoice(".zip,application/zip", multiple = false, _.headOption.foreach(upload), hidden = true)
    SideTabControls.panel(
      SideTabControls.card(fullInfo, InteractionEditorLabel.NetworkEditor("TabDataset"),
        if data.free then SideTabControls.tools(role := "group", aria.label <-- t(InteractionEditorLabel.NetworkEditor("TabDataset")), NetworkDataset.values.toSeq.map(option =>
          button(typ := "button", text <-- t(datasetName(option)), aria.pressed <-- data.source.signal.map(current => (current == Source.BuiltIn(option)).toString),
            onClick --> (_ => data.source.set(Source.BuiltIn(option))))))
        else p(child.maybe <-- data.source.signal.map {
          case Source.BuiltIn(option) => Some(span(text <-- t(datasetName(option))))
          case Source.Uploaded(name, _) => Some(span(name))
        }),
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
        p(role := "alert", child.text <-- problem.signal.combineWith(t(InteractionEditorLabel.NetworkEditor("DatasetFailed"))).map((reason, template) =>
          reason.fold("")(detail => template.filledIn(Seq(detail))))))),
      p(text <-- t(InteractionEditorLabel.NetworkEditor("Origin"))))
  }

  /** Why the network cannot work with the images now: they are loading, failed to load, or are made for another network. */
  def imagesStatus: HtmlElement = p(role := "status", cls := "network-trainer__problem",
    child.text <-- data.images.combineWith(answer.signal.map(_.network.layers).distinct, t(InteractionEditorLabel.NetworkEditor("DatasetLoading")), t(InteractionEditorLabel.NetworkEditor("DatasetFailed")),
      t(InteractionEditorLabel.NetworkEditor("DatasetMisfit"))).map {
      case (Loadable.Pending, _, loading, _, _) => loading
      case (failed: Loadable.Failed, _, _, template, _) => template.filledIn(Seq(failed.message))
      case (Loadable.Ready(set), layers, _, _, template) =>
        if layers.headOption.contains(set.pixels) && layers.lastOption.contains(set.labels.size) then ""
        else template.filledIn(Seq(set.pixels.toString, set.labels.size.toString))
    })

  private def file: Element = {
    val invalid = Var(false)

    def open(chosen: dom.File): Unit = BrowserFiles.bytes(chosen).foreach(bytes =>
      NetVisardFormat.read(String(bytes, UTF_8), data.images.now().toOption.map(_.pixels)) match {
        case Right(read) =>
          invalid.set(false)
          answer.set(read)
        case Left(_) => invalid.set(true)
      })

    val choice = FileChoice(".txt,text/plain", multiple = false, _.headOption.foreach(open), hidden = true)
    SideTabControls.panel(SideTabControls.card(fullInfo, InteractionEditorLabel.NetworkEditor("File"),
      p(text <-- t(InteractionEditorLabel.NetworkEditor("FileHint"))),
      SideTabControls.tools(choice.input,
        SideTabControls.iconButton(UiIcon.Download, t(InteractionEditorLabel.NetworkEditor("FileDownload")),
          onClick --> (_ => fullInfo.contentControl.downloadToDisc.downloadFile(fileName, NetVisardFormat.write(answer.now())))),
        SideTabControls.iconButton(UiIcon.Upload, t(InteractionEditorLabel.NetworkEditor("FileUpload")), onClick --> (_ => choice.open()))),
      p(role := "alert", child.text <-- invalid.signal.combineWith(t(InteractionEditorLabel.NetworkEditor("FileInvalid"))).map((shown, message) => if shown then message else ""))))
  }
}

object NetworkTrainerTabs {
  private val fileName = "network.txt"

  /** The hidden layers typed as numbers with commas between them; none where they make no network ([[NeuralNetwork.isValid]]). */
  private def readLayers(text: String): Option[Seq[Int]] = {
    val parts = text.split("[,;\\s]+").toSeq.filter(_.nonEmpty)
    Some(parts.flatMap(_.toIntOption)).filter(layers => layers.size == parts.size && layers.size <= NeuralNetwork.maxLayers - 2 &&
      layers.forall(neurons => neurons >= 1 && neurons <= NeuralNetwork.maxNeuronsPerLayer))
  }

  private def activationName(activation: Activation): LanguageMapContentId = activation match {
    case Activation.Tanh => InteractionEditorLabel.NetworkEditor("ActivationTanh")
    case Activation.ReLU => InteractionEditorLabel.NetworkEditor("ActivationRelu")
    case Activation.Logistic => InteractionEditorLabel.NetworkEditor("ActivationLogistic")
  }

  private def datasetName(dataset: NetworkDataset): LanguageMapContentId = dataset match {
    case NetworkDataset.Grayscale2x2 => InteractionEditorLabel.NetworkEditor("DatasetGrayscale")
    case NetworkDataset.Flags3x3 => InteractionEditorLabel.NetworkEditor("DatasetSmallFlags")
    case NetworkDataset.Flags6x6 => InteractionEditorLabel.NetworkEditor("DatasetFlags")
    case NetworkDataset.Flags6x6Noise => InteractionEditorLabel.NetworkEditor("DatasetNoisyFlags")
  }
}
