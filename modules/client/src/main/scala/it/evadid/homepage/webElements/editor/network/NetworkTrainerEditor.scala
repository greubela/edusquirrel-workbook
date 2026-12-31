package it.evadid.homepage.webElements.editor.network

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.homepage.control.model.FullInfo
import it.evadid.homepage.webElements.basic.{HtmlTabElement, UiIcon}
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.homepage.webElements.editor.commits.TextDraft
import it.evadid.homepage.webElements.editor.controls.{EditorModes, SideTabControls}
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.network.*
import org.scalajs.dom

import scala.util.Random

/** The network trainer on `answer`, after NetVisard: the drawing with the tabs of what to do with the network
  * ([[NetworkTrainerMode]]) and their controls below it. The side tabs ([[NetworkTrainerTabs]]) hold what the
  * network, the images and its file are, whatever the mode. A training step, a changed weight and a new network each
  * make a new answer; learning rate, number of images and the chosen images are settings of the open editor.
  */
final case class NetworkTrainerEditor(fullInfo: FullInfo, interaction: NetworkTrainingInteraction, answer: Var[NetworkAnswer],
    reset: AnswerReset) extends Editor[NetworkAnswer] {

  private val data = NetworkTrainerData(fullInfo, interaction, answer.now().network)
  private val tabs = NetworkTrainerTabs(fullInfo, interaction, answer, data, reset)
  private val network = answer.signal.map(_.network).distinct
  private val images: Signal[Option[NetworkImages]] = data.images.map(_.toOption)
  /** The images while the network reads them. */
  private val fitting: Signal[Option[NetworkImages]] = images.combineWith(network).map((found, current) => found.filter(_.fits(current)))
  private val classes: Signal[Seq[String]] = fitting.map(_.fold(Nil)(_.labels)).distinct

  private val modes = {
    // At least one, which the interaction makes sure of.
    val offered = NetworkTrainerMode.values.toSeq.filter(interaction.modes.contains)
    EditorModes[NetworkTrainerMode]("network", offered.head, offered.tail, _.toString.toLowerCase, NetworkTrainerEditor.icon,
      mode => t(NetworkTrainerEditor.label(mode)), t(InteractionEditorLabel.NetworkEditor("Modes")))
  }

  /** The neuron whose incoming weights are changed: its layer and its place in it. */
  private val neuron = Var(Option.empty[(Int, Int)])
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

  override def getDomElement(): Element = div(cls := "editor-drawing-area",
    data.binder,
    data.source.signal.changes --> (_ => {
      shownImage.set(None)
      lastStep.set(None)
    }),
    modes.area {
      case NetworkTrainerMode.Weights => mode(Some(neuron), weightControls)
      case NetworkTrainerMode.Train => mode(None, trainingControls)
      case NetworkTrainerMode.Test => mode(None, testControls)
    })

  private def mode(chosen: Option[Var[Option[(Int, Int)]]], controls: HtmlElement): HtmlElement =
    div(cls := "network-trainer", NetworkDrawing(fullInfo, network, values, classes, chosen).element, controls)

  /* Weights */

  /** The chosen neuron's incoming weights, one field each. */
  private def weightControls: HtmlElement = div(cls := "network-trainer__controls",
    child <-- neuron.signal.combineWith(network.map(_.layers).distinct).map((chosen, layers) =>
      chosen.filter((layer, index) => layers.lift(layer).exists(index < _)).fold(p(text <-- t(InteractionEditorLabel.NetworkEditor("ChooseNeuron"))))((layer, index) =>
        incomingWeights(layers, layer, index))))

  private def incomingWeights(layers: Seq[Int], layer: Int, index: Int): HtmlElement = {
    val name = NetworkDrawing.names(fullInfo)
    div(cls := "network-weights", role := "group",
      p(text <-- name.combineWith(t(InteractionEditorLabel.NetworkEditor("IncomingWeights"))).map((nameOf, template) => template.filledIn(Seq(nameOf(layers, layer, index))))),
      div(cls := "network-weights__fields", (0 to layers(layer - 1)).map { from =>
        val connection = NeuralNetwork.Connection(layer - 1, from, index)
        val draft = TextDraft.ofValue[NetworkAnswer, Double](answer, current => current.network.weight(connection).getOrElse(0.0),
          (current, weight) => current.copy(network = current.network.withWeight(connection, weight)), _.toString, _.toDoubleOption.filter(_.isFinite))
        label(span(text <-- name.map(_(layers, layer - 1, from))),
          draft.withUncommittedMark(input(typ := "number", stepAttr := "any", draft.binders), t(InteractionEditorLabel.TextEditor("Uncommitted"))))
      }))
  }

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
          select(NetworkTrainerEditor.learningRates.map(rate => option(value := rate.toString, BigDecimal(rate).bigDecimal.toPlainString)),
            controlled(value <-- learningRate.signal.map(_.toString), onChange.mapToValue.map(_.toDoubleOption).collect { case Some(rate) => rate } --> learningRate))),
        SideTabControls.choiceGroup(t(InteractionEditorLabel.NetworkEditor("Images")),
          SideTabControls.Choices.named(NetworkTrainerEditor.amounts, amountText, amount.signal, amount.set)),
        SideTabControls.tools(SideTabControls.iconButton(UiIcon.Run, fullInfo.signals.textSignal(InteractionEditorLabel.NetworkEditor("Train"), count.map(number => Seq(number.toString))),
          disabled <-- fitting.map(_.isEmpty), onClick --> (_ => train())))),
      tabs.imagesStatus,
      p(role := "status", child.text <-- currentStep.combineWith(classes, t(InteractionEditorLabel.NetworkEditor("StepResult")), t(InteractionEditorLabel.NetworkEditor("Diverged"))).map {
        case (Some(step), _, _, message) if step.diverged => message
        case (Some(step), labels, template, _) => step.last.fold("")((image, chosen) => template.filledIn(Seq(
          labels.lift(image.label).getOrElse(""), labels.lift(chosen).getOrElse(""), step.hitPercent.toString)))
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

  private def testImage(set: NetworkImages, image: NetworkImage, chosen: Signal[Option[Int]]): HtmlElement = {
    val expected = set.labels(image.label)
    val named = chosen.combineWith(t(InteractionEditorLabel.NetworkEditor("TestImage"))).map((found, template) =>
      template.filledIn(Seq(expected, found.flatMap(set.labels.lift).getOrElse(""))))
    button(typ := "button", cls := "network-test", cls("network-test--wrong") <-- chosen.map(_.exists(_ != image.label)),
      title <-- named, aria.label <-- named, aria.pressed <-- shownImage.signal.map(_.exists(_ eq image).toString),
      NetworkTrainerEditor.picture(set, image), span(child.text <-- chosen.map(_.flatMap(set.labels.lift).getOrElse(""))),
      onClick --> (_ => shownImage.set(Some(image))))
  }

  override val sideTabs: Signal[Seq[HtmlTabElement[Any]]] = Val(tabs.all)

  override def dismissOnOutsideClick: Boolean = false
}

object NetworkTrainerEditor {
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
