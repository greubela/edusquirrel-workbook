package it.evadid.homepage.workbook.htmlRenderer.interactionRenderer.steps

import com.raquo.laminar.api.L.*
import it.evadid.vm.execution.data.ListCommand

/** A number list as bars named `name`, each with its value and index; the positions `operation` read or changed stand out. */
object NumberBars {
  def apply(list: Seq[Int], operation: Option[ListCommand], name: Signal[String]): Element = {
    val low = (list :+ 0).min
    val range = ((list :+ 0).max - low).max(1)
    ol(cls := "sort-steps", aria.label <-- name,
      list.zipWithIndex.map { (value, index) =>
        val emphasis = if operation.exists(_.changes(index)) then " sort-bar--changed" else if operation.exists(_.reads(index)) then " sort-bar--read" else ""
        li(cls := s"sort-bar$emphasis",
          div(cls := "sort-bar__column", div(cls := "sort-bar__fill",
            styleAttr := s"--sort-bar-height: ${math.round(8 + 92.0 * (value - low) / range)}%")),
          span(cls := "sort-bar__value", value.toString),
          span(cls := "sort-bar__index", index.toString))
      })
  }
}
