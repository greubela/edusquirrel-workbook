package it.evadid.homepage.webElements.editor.code.ComponentEditor.codemirror

import com.raquo.airstream.ownership.Subscription
import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.facades.CodeMirror
import it.evadid.facades.CodeMirror.{CodeMirrorHandle, EditorConfig}
import it.evadid.homepage.webElements.HtmlAppElement

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** `code` highlighted as `language`, read-only; plain text until CodeMirror has loaded. Released on unmount. */
final case class CodeMirrorDisplay(code: Signal[String], language: ProgrammingLanguage) extends HtmlAppElement {

  private val handle = Var(Option.empty[CodeMirrorHandle])

  override def getDomElement(): Element = div(
    cls := "code-mirror-display",
    pre(cls := "code-mirror-display__fallback", hidden <-- handle.signal.map(_.nonEmpty), child.text <-- code),
    div(
      cls := "code-editor code-mirror-editor",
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
              current.foreach(value => if native.getDoc() != value then native.setDoc(value))(using ctx.owner)
            }
          }
      }
    )
  )
}
