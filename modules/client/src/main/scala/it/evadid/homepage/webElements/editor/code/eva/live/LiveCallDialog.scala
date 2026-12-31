package it.evadid.homepage.webElements.editor.code.eva.live

import com.raquo.laminar.api.L.{label as labelTag, *}
import it.evadid.core.datastructures.language.LanguageMapContent.filledIn
import it.evadid.homepage.webElements.basic.ModalDialog
import it.evadid.vm.live.{LiveCall, LiveProgram, LiveState}

/** Asks for what a [[LiveCall]] needs, as BlueJ does: a new object's name or, optionally, the returned value's, and an
  * expression per parameter; below them the line of the program the entries make, which `run` gets. A name already
  * taken gets a number ([[LiveProgram.freeName]]).
  */
final class LiveCallDialog(labels: LiveLabels, run: Observer[String]) {
  private val request = Var(Option.empty[LiveCallDialog.Request])

  /** Runs `call` at once where it needs no entry, else asks for them; `name` is suggested for a new object. */
  def open(call: LiveCall, program: LiveProgram, state: LiveState, name: String = ""): Unit =
    if call.parameters.isEmpty && call.gives == LiveCall.Gives.Nothing then run.onNext(call.line(Nil, None))
    else request.set(Some(LiveCallDialog.Request(call, program, state, Var(LiveCallDialog.Entered(name, call.parameters.map(_ => ""))))))

  private def close(): Unit = request.set(None)

  private def field(caption: Modifier[HtmlElement], entered: Signal[String], hint: String, enter: String => Unit): Element =
    labelTag(cls := "structure-editor__field", span(caption),
      input(typ := "text", autoComplete := "off", spellCheck := false, placeholder := hint, controlled(value <-- entered, onInput.mapToValue --> enter)))

  private def render(current: LiveCallDialog.Request): Element = {
    val call = current.call
    val entered = current.entered
    val line = entered.signal.map(current.line)
    dialogTag(cls := "structure-editor__dialog", aria.label := call.label, ModalDialog.whileMounted(() => close()),
      form(cls := "live-dialog",
        onSubmit.preventDefault.compose(_.sample(line)) --> (_.foreach { written =>
          close()
          run.onNext(written)
        }),
        h2(cls := "structure-editor__dialog-title live-dialog__call", call.label),
        div(cls := "structure-editor__dialog-fields",
          Option.when(call.gives != LiveCall.Gives.Nothing)(
            field(child.text <-- (if call.gives == LiveCall.Gives.Object then labels.objectName else labels.resultName),
              entered.signal.map(_.name), "", name => entered.update(_.copy(name = name)))),
          call.parameters.zipWithIndex.map((parameter, index) =>
            field(parameter.text, entered.signal.map(_.arguments(index)), "",
              argument => entered.update(now => now.copy(arguments = now.arguments.updated(index, argument)))))),
        p(cls := "live-dialog__line", child.text <-- labels.line, " ", code(child.text <-- line.map(_.getOrElse("…")))),
        p(cls := "structure-editor__dialog-error", role := "status", child.text <-- entered.signal.combineWith(labels.invalidName, labels.missing)
          .map((now, invalid, missing) =>
            if current.badName(now) then invalid
            else Some(call.missing(now.arguments).map(_.name)).filter(_.nonEmpty).fold("")(names => missing.filledIn(Seq(names.mkString(", ")))))),
        div(cls := "structure-editor__dialog-actions",
          button(typ := "button", cls := "structure-editor__button", child.text <-- labels.cancel, onClick --> (_ => close())),
          button(typ := "submit", cls := "structure-editor__button", disabled <-- line.map(_.isEmpty), child.text <-- labels.ok))))
  }

  val element: Modifier[HtmlElement] = child.maybe <-- request.signal.map(_.map(render))
}

object LiveCallDialog {
  private final case class Entered(name: String, arguments: Vector[String])

  private final case class Request(call: LiveCall, program: LiveProgram, state: LiveState, entered: Var[Entered]) {
    private def name(now: Entered): Option[String] = Some(now.name.trim).filter(_.nonEmpty)

    /** Whether the name is one Python does not allow, or a new object's is missing. */
    def badName(now: Entered): Boolean = name(now).fold(call.gives == LiveCall.Gives.Object)(program.freeName(_, state).isEmpty)

    /** The line the entries make, once they are complete. */
    def line(now: Entered): Option[String] = Option.unless(badName(now) || call.missing(now.arguments).nonEmpty)(
      call.line(now.arguments, name(now).flatMap(program.freeName(_, state))))
  }
}
