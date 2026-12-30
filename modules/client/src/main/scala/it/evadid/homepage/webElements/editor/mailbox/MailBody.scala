package it.evadid.homepage.webElements.editor.mailbox

import com.raquo.laminar.api.L.*
import org.scalajs.dom
import scala.scalajs.js

/** Rebuild an inert HTML fragment. No supplied attributes, URLs or active content reach the document. */
object MailBody {
  private val allowed = Set("P", "DIV", "SPAN", "BR", "STRONG", "B", "EM", "I", "U", "H1", "H2", "H3", "H4", "UL", "OL", "LI", "TABLE", "TBODY", "THEAD", "TR", "TD", "TH", "BLOCKQUOTE", "HR")
  private val discard = Set("SCRIPT", "STYLE", "IFRAME", "OBJECT", "EMBED", "SVG", "MATH", "FORM", "INPUT", "VIDEO", "AUDIO", "LINK", "META", "BASE")

  def allowedImage(value: String): Boolean = value.toLowerCase.matches("pics/[A-Za-z0-9_.-]+\\.(png|jpg|jpeg|gif|webp)") && !value.contains("..")

  private def fragment(html: String): dom.DocumentFragment = {
    val template = dom.document.createElement("template").asInstanceOf[js.Dynamic]
    template.innerHTML = html
    template.content.asInstanceOf[dom.DocumentFragment]
  }

  /** A mail's `body` as plain text; `html` says whether it is HTML ([[it.evadid.workbook.interactions.mailbox.Mail.bodyHtml]]). */
  def plainText(body: String, html: Boolean): String = if (html) fragment(body).textContent else body

  /** Links report their destination to `point` while pointed at or focused, to `leave` afterwards and to `follow`
    * when clicked; following is only simulated. `imageUrl` locates an allowed image, or is `None` without image directory.
    */
  def render(body: String, html: Boolean, imageUrl: String => Option[String], point: String => Unit, leave: () => Unit,
      follow: String => Unit): Element = div(
    cls := "mail-body", cls("mail-body--plain") := !html,
    onMountCallback { ctx =>
      if (!html) ctx.thisNode.ref.textContent = body
      else {
        def append(source: dom.Node, target: dom.Node): Unit = {
          if (source.nodeType == 3) target.appendChild(dom.document.createTextNode(source.textContent))
          else if (source.nodeType == 1) {
            val original = source.asInstanceOf[dom.Element]
            val tag = original.tagName.toUpperCase
            if (!discard.contains(tag)) {
              val clean: dom.Element = if (tag == "A") {
                val b = dom.document.createElement("button").asInstanceOf[dom.html.Button]
                b.`type` = "button";
                b.className = "mail-link"
                val url = Option(original.getAttribute("href")).getOrElse("")
                b.title = url
                b.onmouseenter = _ => point(url)
                b.onmouseleave = _ => leave()
                b.onfocus = _ => point(url)
                b.onblur = _ => leave()
                b.onclick = _ => follow(url)
                b
              } else if (tag == "IMG") {
                val src = Option(original.getAttribute("src")).getOrElse("")
                val url = Option.when(allowedImage(src))(imageUrl(src)).flatten
                if (url.isDefined) {
                  val img = dom.document.createElement("img").asInstanceOf[dom.html.Image]
                  img.src = url.get;
                  img.alt = Option(original.getAttribute("alt")).getOrElse("")
                  img
                } else {
                  val replacement = dom.document.createElement("span")
                  replacement.textContent = Option(original.getAttribute("alt")).getOrElse("")
                  replacement
                }
              } else dom.document.createElement(if (allowed.contains(tag)) tag.toLowerCase else "span")
              // Only a small set of presentation hints from the original teaching examples.
              val style = Option(original.getAttribute("style")).getOrElse("").toLowerCase
              if (style.contains("text-align: center") || style.contains("text-align:center")) clean.classList.add("mail-body--center")
              if (style.contains("font-size:10pt") || style.contains("font-size: 10pt")) clean.classList.add("mail-body--small")
              if (style.contains("background")) clean.classList.add("mail-body--panel")
              (0 until source.childNodes.length).foreach(index => append(source.childNodes(index), clean))
              target.appendChild(clean)
            }
          }
        }

        val inert = fragment(body)
        (0 until inert.childNodes.length).foreach(index => append(inert.childNodes(index), ctx.thisNode.ref))
      }
    }
  )
}
