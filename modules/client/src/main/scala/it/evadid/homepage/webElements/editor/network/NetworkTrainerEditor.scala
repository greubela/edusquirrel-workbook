package it.evadid.homepage.webElements.editor.network

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.core.datastructures.number.DecimalText
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{HtmlTabElement, UiIcon}
import it.evadid.homepage.webElements.editor.{AnswerReset, NumberField}
import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.homepage.webElements.editor.commits.TextDraft
import it.evadid.homepage.webElements.editor.controls.{EditorModes, SideTabControls}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.abstractions.grading.NumberMode
import it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.pixel.PixelGrid
import it.evadid.workbook.interactions.network.*
import it.evadid.workbook.interactions.pixel.BinaryPixelImage
import org.scalajs.dom

import scala.util.Random

/** The network trainer on `answer`, after NetVisard: the drawing with the tabs of what to do with the network
  * ([[NetworkTrainerMode]]) and their controls below it; the weights are changed in the drawing itself, with a hint
  * above it. The side tabs ([[NetworkTrainerTabs]]) hold what the network, the images and its file are, whatever the mode. A training step, a changed weight and a new network each
  * make a new answer; learning rate, number of images and the chosen images are settings of the open editor.
  */
final case class NetworkTrainerEditor(fullInfo: FullInfo, interaction: NetworkTrainingInteraction, answer: Var[NetworkAnswer],
    reset: AnswerReset) extends Editor[NetworkAnswer] {

  private val data = NetworkTrainerData(fullInfo, interaction, answer.now().network)
  private val tabs = NetworkTrainerTabs(fullInfo, interaction, answer, data, reset)
  private val network = answer.signal.map(_.network).distinct
  private val images: Signal[Option[NetworkImages]] = data.images.map(_.toOption)
  /** The images while the network reads them. */
  private val fitting: Signal[Option[NetworkImages]] = data.fitting(network)
  private val classes: Signal[Seq[String]] = data.classes(network)

  private val modes = {
    // At least one, which the interaction makes sure of.
    val offered = NetworkTrainerMode.values.toSeq.filter(interaction.modes.contains)
    EditorModes[NetworkTrainerMode]("network", offered.head, offered.tail, _.toString.toLowerCase, NetworkTrainerEditor.icon,
      mode => t(NetworkTrainerEditor.label(mode)), t(InteractionEditorLabel.NetworkEditor("Modes")))
  }

  /** The weights being changed. */
  private val choice = Var(Option.empty[NetworkChoice])
  /** The image whose way through the network the drawing shows. */
  private val shownImage = Var(Option.empty[NetworkImage])
  private val values: Signal[Option[Seq[Seq[Double]]]] = shownImage.signal.combineWith(network).map((image, current) =>
    image.filter(_.colors.size == current.inputs).map(shown => current.values(shown.input)))

  private val learningRate = Var(NetworkTrainerEditor.learningRates.last)
  private val amount = Var[TrainingAmount](TrainingAmount.Images(100))
  /** The last training step with the network it left as the answer: its own, or the one before where it diverged. */
  private val lastStep = Var(Option.empty[(NeuralNetwork, TrainingStep)])
  /** The last step while the answer still is the network it left. */
  private val currentStep: Signal[Option[TrainingStep]] =
    lastStep.signal.combineWith(network).map((last, current) => last.collect { case (left, step) if left == current => step })

  private def t(id: LanguageMapContentId): Signal[String] = fullInfo.signals.textSignal(id)

  override def getDomElement(): Element = modes.area(
    data.binder,
    data.source.signal.changes --> (_ => {
      shownImage.set(None)
      lastStep.set(None)
    })) {
      case NetworkTrainerMode.Weights => div(cls := "network-trainer",
        p(cls := "network-trainer__hint", text <-- t(if interaction.thresholds then InteractionEditorLabel.NetworkEditor("ThresholdsHint")
          else InteractionEditorLabel.NetworkEditor("WeightsHint"))),
        NetworkDrawing.of(fullInfo, interaction, network, values, classes, Some(NetworkDrawing.Editing(choice, weightField, thresholdField, toggle))))
      case NetworkTrainerMode.Train => mode(trainingControls)
      case NetworkTrainerMode.Test => mode(testControls)
    }

  private def mode(controls: HtmlElement): HtmlElement =
    div(cls := "network-trainer", NetworkDrawing.of(fullInfo, interaction, network, values, classes), controls)

  /* Weights */

  private def weightField(connection: NeuralNetwork.Connection, name: Signal[String]): HtmlElement =
    numberField(_.weight(connection), _.withWeight(connection, _), name)

  private def thresholdField(neuron: NetworkChoice.Neuron, name: Signal[String]): HtmlElement =
    numberField(_.threshold(neuron.layer, neuron.index), _.withThreshold(neuron.layer, neuron.index, _), name)

  /** The field of a number of the network. */
  private def numberField(read: NeuralNetwork => Option[Double], write: (NeuralNetwork, Double) => NeuralNetwork, name: Signal[String]): HtmlElement =
    NumberField(fullInfo, TextDraft.ofValue[NetworkAnswer, Double](answer, current => read(current.network).getOrElse(0.0),
      (current, number) => current.copy(network = write(current.network, number)),
      DecimalText(_),
      NumberMode.Decimal.read(_).map(_.value.toDouble).filter(_.isFinite)), NumberMode.Decimal, Some(name))

  private def toggle(connection: NeuralNetwork.Connection): Unit = 
    answer.update(current => current.copy(network = current.network.toggled(connection)))

  /* Training */

  private def train(): Unit = data.images.now().toOption.filter(_.fits(answer.now().network)).foreach { images =>
    val step = NetworkRuns.train(answer.now().network, images, amount.now().of(images.training.size), learningRate.now(), Random.nextLong())
    lastStep.set(Some((if step.diverged then answer.now().network else step.network) -> step))
    if !step.diverged then {
      shownImage.set(step.last.map(_._1))
      answer.update(_.after(step))
    }
  }

  private def amountText(of: TrainingAmount): Signal[String] = of match {
    case TrainingAmount.Images(number) => Val(number.toString)
    case TrainingAmount.Half => t(InteractionEditorLabel.NetworkEditor("Half"))
    case TrainingAmount.All => t(InteractionEditorLabel.NetworkEditor("All"))
  }

  private def trainingControls: HtmlElement = {
    val count = amount.signal.combineWith(images).map((chosen, found) => found.fold(0)(set => chosen.of(set.training.size)))
    div(cls := "network-trainer__controls",
      div(cls := "network-trainer__row",
        label(span(text <-- t(InteractionEditorLabel.NetworkEditor("LearningRate"))),
          select(NetworkTrainerEditor.learningRates.map(rate => option(value := rate.toString, DecimalText(rate))),
            controlled(value <-- learningRate.signal.map(_.toString), onChange.mapToValue.map(_.toDoubleOption).collect { case Some(rate) => rate } --> learningRate))),
        SideTabControls.choiceGroup(t(InteractionEditorLabel.NetworkEditor("Images")),
          SideTabControls.Choices.named(NetworkTrainerEditor.amounts, amountText, amount.signal, amount.set)),
        SideTabControls.tools(SideTabControls.iconButton(UiIcon.Run, fullInfo.signals.textSignal(InteractionEditorLabel.NetworkEditor("Train"), count.map(number => Seq(number.toString))),
          disabled <-- fitting.map(_.forall(_.training.isEmpty)), onClick --> (_ => train())))),
      tabs.imagesStatus,
      p(role := "status", child.text <-- currentStep.combineWith(classes, t(InteractionEditorLabel.NetworkEditor("StepResult")), t(InteractionEditorLabel.NetworkEditor("Diverged"))).map {
        case (Some(step), _, _, message) if step.diverged => message
        case (Some(step), labels, template, _) => step.last.fold("")((image, chosen) => template.filledIn(Seq(
          labels.lift(image.label).getOrElse(""), chosen.flatMap(labels.lift).getOrElse(NetworkTrainerEditor.noClass), step.hitPercent.toString)))
        case _ => ""
      }))
  }

  /* Testing */

  /** Every test image classified by the network as it is, the wrong ones marked; an image shows its way through the
    * network.
    */
  private def testControls: HtmlElement = {
    val result: Signal[Option[NetworkTest]] = images.combineWith(network).map((found, current) => found.flatMap(NetworkRuns.test(current, _)))
    div(cls := "network-trainer__controls",
      tabs.imagesStatus,
      p(role := "status", child.text <-- result.combineWith(t(InteractionEditorLabel.NetworkEditor("TestResult"))).map((test, template) => test.fold("")(found =>
        template.filledIn(Seq(found.percent.toString, found.correct.toString, found.total.toString))))),
      child.maybe <-- fitting.distinct.map(_.map(set => div(
        p(cls := "network-trainer__hint", text <-- t(InteractionEditorLabel.NetworkEditor("TestHint"))),
        div(cls := "network-tests", set.test.zipWithIndex.map((image, i) => testImage(set, image, result.map(_.flatMap(_.chosen.lift(i))).distinct)))))))
  }

  private def testImage(set: NetworkImages, image: NetworkImage, chosen: Signal[Option[Option[Int]]]): HtmlElement = {
    val expected = set.labels(image.label)
    // What the network takes the image for, once it is tested.
    val recognized = chosen.map(_.map(_.flatMap(set.labels.lift).getOrElse(NetworkTrainerEditor.noClass)))
    val named = recognized.combineWith(t(InteractionEditorLabel.NetworkEditor("TestImage"))).map((found, template) =>
      template.filledIn(Seq(expected, found.getOrElse(""))))
    button(typ := "button", cls := "network-test", cls("network-test--wrong") <-- chosen.map(_.exists(!_.contains(image.label))),
      title <-- named, aria.label <-- named, aria.pressed <-- shownImage.signal.map(_.exists(_ eq image).toString),
      if interaction.thresholds then PixelGrid.small(BinaryPixelImage(set.height, set.width, image.on)) else NetworkTrainerEditor.picture(set, image),
      span(child.text <-- recognized.map(_.getOrElse(""))),
      onClick --> (_ => shownImage.set(Some(image))))
  }

  override val sideTabs: Signal[Seq[HtmlTabElement[Any]]] = Val(tabs.all)

  override def dismissOnOutsideClick: Boolean = false
}

object NetworkTrainerEditor {
  /** Shown where the network takes an image for no class, or for several alike. */
  private val noClass = "–"

  /** The learning rates and numbers of images to choose from, as in NetVisard. */
  private val learningRates: Seq[Double] = Seq(0.0001, 0.001, 0.01, 0.02, 0.1)
  private val amounts: Seq[TrainingAmount] =
    Seq(TrainingAmount.Images(1), TrainingAmount.Images(10), TrainingAmount.Images(100), TrainingAmount.Half, TrainingAmount.All)

  private def icon(mode: NetworkTrainerMode): UiIcon = mode match {
    case NetworkTrainerMode.Weights => UiIcon.Edit
    case NetworkTrainerMode.Train => UiIcon.Run
    case NetworkTrainerMode.Test => UiIcon.Zoom
  }

  private def label(mode: NetworkTrainerMode): LanguageMapContentId = mode match {
    case NetworkTrainerMode.Weights => InteractionEditorLabel.NetworkEditor("ModeWeights")
    case NetworkTrainerMode.Train => InteractionEditorLabel.NetworkEditor("ModeTrain")
    case NetworkTrainerMode.Test => InteractionEditorLabel.NetworkEditor("ModeTest")
  }

  /** `image` pixel by pixel; the style sheet scales it. */
  private def picture(set: NetworkImages, image: NetworkImage): HtmlElement = canvasTag(aria.hidden := true, inContext { canvas =>
    canvas.ref.width = set.width
    canvas.ref.height = set.height
    onMountCallback(_ => Option(canvas.ref.getContext("2d")).foreach { found =>
      val context = found.asInstanceOf[dom.CanvasRenderingContext2D]
      image.colors.zipWithIndex.foreach { (color, i) =>
        context.fillStyle = color.toHex()
        context.fillRect(i % set.width, i / set.width, 1, 1)
      }
    })
  })
}
