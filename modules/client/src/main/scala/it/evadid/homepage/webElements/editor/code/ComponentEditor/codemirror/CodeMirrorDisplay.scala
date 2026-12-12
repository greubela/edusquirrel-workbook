package it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror

import com.raquo.airstream.ownership.Subscription
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.facades.CodeMirror
import it.evadid.facades.CodeMirror.{CodeMirrorHandle, EditorConfig}
import it.evadid.homepage.webElements.HtmlAppElement
import it.evadid.vm.conversion.layer.SourceSpan

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue
import scala.scalajs.js

/** Choosing a statement of the shown code by pointer: the statement covering the hovered line is marked, a click on it
  * chooses it. `statementOn` gives the statement a line belongs to, `chosen` the first line of the chosen statement;
  * `choose` receives that first line. Nothing is chosen while `locked`.
  */
final case class StatementPicking(statementOn: Signal[Int => Option[SourceSpan]], chosen: Signal[Option[Int]],
    choose: Int => Unit, locked: Signal[Boolean])

/** `code` highlighted as `language`, read-only; plain text until CodeMirror has loaded. With `picking`, statements are
  * chosen by clicking their lines. Released on unmount.
  */
final case class CodeMirrorDisplay(code: Signal[String], language: ProgrammingLanguage, picking: Option[StatementPicking] = None)
    extends HtmlAppElement {

  private val handle = Var(Option.empty[CodeMirrorHandle])
  /** The line under the pointer, while it is over the code. */
  private val hoveredLine = Var(Option.empty[Int])

  private def lineAt(event: org.scalajs.dom.MouseEvent): Option[Int] =
    handle.now().flatMap(_.lineAt(event.clientX, event.clientY).toOption)

  private def pickingModifiers(picking: StatementPicking): Seq[Modifier[HtmlElement]] = Seq(
    cls("code-mirror-display--picking") <-- picking.locked.map(!_),
    onMouseMove --> (event => hoveredLine.set(lineAt(event))),
    onMouseLeave --> (_ => hoveredLine.set(None)),
    onClick.compose(_.withCurrentValueOf(picking.statementOn, picking.locked)) --> { (event, statementOn, locked) =>
      if !locked then lineAt(event).flatMap(statementOn).foreach(span => picking.choose(span.startLine))
    })

  /** The hovered and chosen statements on their whole lines, as [[CodeMirrorHandle.setStatementMarks]] takes them. */
  private val marks: Signal[js.Array[js.Object]] = picking.fold(Val(js.Array[js.Object]())) { picking =>
    picking.statementOn.combineWith(picking.chosen, hoveredLine.signal, picking.locked).map { (statementOn, chosen, hovered, locked) =>
      def mark(span: SourceSpan, kind: String): js.Object = js.Dynamic.literal(startLine = span.startLine, endLine = span.endLine, kind = kind)
      val chosenMark = chosen.flatMap(statementOn).filter(span => chosen.contains(span.startLine)).map(mark(_, "chosen"))
      val hoveredMark = hovered.filterNot(_ => locked).flatMap(statementOn).map(mark(_, "hovered"))
      js.Array((hoveredMark.toSeq ++ chosenMark.toSeq)*)
    }
  }

  override def getDomElement(): Element = div(
    cls := "code-mirror-display",
    pre(cls := "code-mirror-display__fallback", hidden <-- handle.signal.map(_.nonEmpty), child.text <-- code),
    div(
      cls := "code-editor code-mirror-editor",
      picking.toSeq.flatMap(pickingModifiers),
      onMountCallback { ctx =>
        val lifetime = new Subscription(ctx.owner, () => ())
        val current = code.observe(using ctx.owner)
        CodeMirror.editor(EditorConfig(ctx.thisNode.ref, current.now(), language = CodeMirrorEditor.languageToJs(language), readOnly = true))
          .createInstance().foreach { native =>
            if lifetime.isKilled || !ctx.thisNode.ref.isConnected then native.destroy()
            else {
              new Subscription(ctx.owner, () => {
                native.destroy()
                handle.set(None)
              })
              handle.set(Some(native))
              // Marks after the text they belong to: a new text removes the marks of the previous one.
              current.combineWith(marks).foreach { (value, marked) =>
                if native.getDoc() != value then native.setDoc(value)
                native.setStatementMarks(marked)
              }(using ctx.owner)
            }
          }
      }
    )
  )
}
