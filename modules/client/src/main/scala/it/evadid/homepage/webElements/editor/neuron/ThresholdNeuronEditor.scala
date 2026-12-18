package it.evadid.homepage.webElements.editor.neuron

import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.workbook.abstractions.WorkbookContentLabel.DigitalWorkbooks
import it.evadid.homepage.control.model.FullInfo

import com.raquo.laminar.api.L.*
import it.evadid.homepage.webElements.editor.AnswerReset
import it.evadid.homepage.webElements.basic.{LabelSelection, ParsedDraft}
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.workbook.interactions.neuron.*
import it.evadid.core.datastructures.language.LanguageMapContentId

case class ThresholdNeuronEditor(fullInfo: FullInfo, state: Var[NeuronParameters], labels: Seq[LanguageMapContentId], examples: Seq[NeuronExample], reset: AnswerReset)
  extends HtmlAppElement {
  /** A draft per weight and the threshold; a number enters the answer only where it is safe for every example. */
  private def field(get: NeuronParameters => Double, set: (NeuronParameters, Double) => NeuronParameters): ParsedDraft[Double] =
    ParsedDraft[Double](state.signal.map(get), v => state.update(set(_, v)), _.toString,
      _.toDoubleOption.filter(v => v.isFinite && set(state.now(), v).safeFor(examples)))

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
          input(typ := "number", stepAttr := "any", weights(i).binders))
      },
      label(span(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("threshold"))), input(typ := "number", stepAttr := "any", threshold.binders)),
      reset.button(fullInfo.signals.textSignal(DigitalWorkbooks("reset")))
    ),
    p(cls := "neuron-error", role := "alert", text <-- LabelSelection(invalid, Seq("invalidNumbers"), (key => fullInfo.signals.textSignal(DigitalWorkbooks(key))))(Option.when(_)("invalidNumbers"))),
    div(cls := "neuron-results", table(
      caption(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("examples"))),
      thead(tr(th(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("example"))), labels.map(id => th(text <-- fullInfo.signals.textSignal(id))),
        th(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("sum"))), th(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("output"))), th(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("expected"))), th(text <-- fullInfo.signals.textSignal(DigitalWorkbooks("result"))))),
      tbody(examples.map(e => tr(
        th(text <-- fullInfo.signals.textSignal(e.label)), e.inputs.map(x => td(x.toInt.toString)),
        td(text <-- state.signal.map(_.weightedSum(e.inputs).toString)),
        td(text <-- state.signal.map(p => binary(p.activates(e.inputs)))), td(binary(e.expected)),
        td(text <-- LabelSelection(state.signal.map(_.activates(e.inputs) == e.expected), Seq("matches", "differs"), (key => fullInfo.signals.textSignal(DigitalWorkbooks(key))))(b =>
          Some(if b then "matches" else "differs")))
      )))
    )),
    p(role := "status", aria.live := "polite", text <-- state.signal.map(p => examples.count(e => p.activates(e.inputs) == e.expected))
      .combineWith(fullInfo.signals.textSignal(DigitalWorkbooks("neuronProgress"))).map((count, text) => text.filledIn(Seq(count.toString, examples.size.toString))))
  )

  override def dismissOnOutsideClick: Boolean = false
}
