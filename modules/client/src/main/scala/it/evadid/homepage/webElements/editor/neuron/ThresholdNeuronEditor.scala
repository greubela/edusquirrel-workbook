package it.evadid.homepage.webElements.editor.neuron

import it.evadid.homepage.webElements.editor.abstractions.Editor
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks
import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.homepage.webElements.editor.commits.TextDraft
import it.evadid.workbook.abstractions.InteractionEditorLabel
import it.evadid.workbook.interactions.neuron.*
import it.evadid.core.datastructures.language.LanguageMapContentId

case class ThresholdNeuronEditor(fullInfo: FullInfo, answer: Var[NeuronParameters], labels: Seq[LanguageMapContentId], examples: Seq[NeuronExample], reset: AnswerReset)
  extends Editor[NeuronParameters] {
  /** A draft per weight and the threshold; a number enters the answer only where it is safe for every example. */
  private def field(get: NeuronParameters => Double, set: (NeuronParameters, Double) => NeuronParameters): TextDraft[Unit] =
    TextDraft.ofValue[NeuronParameters, Double](answer, get, set, _.toString,
      _.toDoubleOption.filter(v => v.isFinite && set(answer.now(), v).safeFor(examples)))

  private val weights = labels.indices.map(i => field(_.weights(i), (p, v) => p.copy(weights = p.weights.updated(i, v))))
  private val threshold = field(_.threshold, (p, v) => p.copy(threshold = v))
  private val invalid = Signal.combineSeq((weights :+ threshold).map(_.invalid)).map(_.exists(identity))


  private def binary(value: Boolean): String = if value then "1" else "0"

  override def getDomElement(): Element = div(cls := "neuron-editor",
    h2(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("neuronTitle"))), p(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("neuronExplanation"))),
    div(cls := "neuron-controls",
      labels.zipWithIndex.map { (labelId, i) =>
        label(
          span(text <-- fullInfo.signals.textSignal(labelId)),
          weights(i).withUncommittedMark(input(typ := "number", stepAttr := "any", weights(i).binders), fullInfo.signals.textSignal(InteractionEditorLabel.TextEditor("Uncommitted"))))
      },
      label(span(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("threshold"))), threshold.withUncommittedMark(input(typ := "number", stepAttr := "any", threshold.binders), fullInfo.signals.textSignal(InteractionEditorLabel.TextEditor("Uncommitted")))),
      reset.button(fullInfo.signals.textSignal(DigitalWorkbooks("reset")))
    ),
    p(cls := "neuron-error", role := "alert", text <-- LabelSelection(invalid, Seq("invalidNumbers"), (key => fullInfo.signals.textSignal(DigitalWorkbooks(key))))(Option.when(_)("invalidNumbers"))),
    div(cls := "neuron-results", table(
      caption(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("examples"))),
      thead(tr(th(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("example"))), labels.map(id => th(text <-- fullInfo.signals.textSignal(id))),
        th(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("sum"))), th(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("output"))), th(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("expected"))), th(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("result"))))),
      tbody(examples.map(e => tr(
        th(text <-- fullInfo.signals.textSignal(e.label)), e.inputs.map(x => td(x.toInt.toString)),
        td(text <-- answer.signal.map(_.weightedSum(e.inputs).toString)),
        td(text <-- answer.signal.map(p => binary(p.activates(e.inputs)))), td(binary(e.expected)),
        td(text <-- LabelSelection(answer.signal.map(_.activates(e.inputs) == e.expected), Seq("matches", "differs"), (key => fullInfo.signals.textSignal(DigitalWorkbooks(key))))(b =>
          Some(if b then "matches" else "differs")))
      )))
    )),
    p(role := "status", aria.live := "polite", text <-- answer.signal.map(p => examples.count(e => p.activates(e.inputs) == e.expected))
      .combineWith(fullInfo.signals.textSignal(DigitalWorkbooks("neuronProgress"))).map((count, text) => text.filledIn(Seq(count.toString, examples.size.toString))))
  )

  override def dismissOnOutsideClick: Boolean = false
}
