package it.evadid.homepage.webElements.editor.code.BlockEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.geometry.{Bounds, Point}
import it.evadid.homepage.webElements.basic.LabelSelection
import it.evadid.vm.BeProgram
import it.evadid.vm.editing.{BeNodePath, BeValueInput}
import it.evadid.vm.editing.BeValueInput.Kind

/** The popup editing one value of the program (parameter, repeat count or assigned value).
  *
  * It accepts an expression of the value's type; Apply, disabled while the draft is rejected, replaces the
  * program in `program`. Any change of the program closes the popup, whatever its origin.
  */
final class BlockValueEditor(program: Var[BeProgram], labels: BlockEditorLabels, workspace: BlockWorkspace) {
  import BlockValueEditor.ValueEdit

  private val editing = Var(Option.empty[ValueEdit])

  /** Opens the popup below a value of the drawing. */
  val open: Observer[(BeNodePath, Bounds[Double])] = Observer { (path, bounds) =>
    BeValueInput.textAt(program.now(), path).foreach(text =>
      editing.set(Some(ValueEdit(path, text, workspace.workspacePosition(Point(bounds.startX, bounds.endY))))))
  }

  /** The popup while a value is edited, and closing it when the program changes. */
  def popup: Seq[Modifier[HtmlElement]] = Seq(
    program.signal.changes --> (_ => editing.set(None)),
    child.maybe <-- editing.signal.map(_.map(edit => edit.path -> edit.anchor)).distinct.map(_.map(element))
  )

  private def commit(): Unit = editing.now().foreach { edit =>
    BeValueInput.update(program.now(), edit.path, edit.draft).foreach { edited =>
      editing.set(None)
      program.set(edited)
    }
  }

  private def element(path: BeNodePath, anchor: Point[Double]): Element = {
    val rejected = program.signal.combineWith(editing.signal).map((current, edit) =>
      edit.flatMap(value => BeValueInput.update(current, value.path, value.draft).left.toOption).map(_.expected))
    val errorId = s"block-editor-value-error-${path.roles.mkString("-").hashCode.abs}"
    div(
      cls := "block-editor__popup", role := "dialog", aria.label <-- labels.editValue,
      styleAttr := s"left: ${anchor.x}px; top: ${anchor.y + 4}px",
      onPointerDown --> (_.stopPropagation()),
      label(cls := "block-editor__popup-label",
        span(child.text <-- labels.editValue),
        input(typ := "text", cls := "block-editor__popup-input",
          value <-- editing.signal.map(_.map(_.draft).getOrElse("")),
          aria.invalid <-- rejected.map(_.nonEmpty.toString),
          aria.describedBy := errorId,
          onMountCallback(context => context.thisNode.ref.select()),
          onInput.mapToValue --> (draft => editing.update(_.map(_.copy(draft = draft)))),
          onKeyDown --> { event =>
            event.key match {
              case "Enter" => event.preventDefault(); commit()
              case "Escape" => event.preventDefault(); editing.set(None)
              case _ => ()
            }
          })),
      p(idAttr := errorId, cls := "block-editor__popup-error", role := "alert",
        child.text <-- LabelSelection(rejected, Kind.values, labels.invalid)(identity)),
      div(cls := "block-editor__popup-actions",
        button(typ := "button", cls := "block-editor__popup-apply", disabled <-- rejected.map(_.nonEmpty),
          child.text <-- labels.apply, onClick --> (_ => commit())),
        button(typ := "button", cls := "block-editor__popup-cancel", child.text <-- labels.cancel,
          onClick --> (_ => editing.set(None))))
    )
  }
}

object BlockValueEditor {
  /** The edited value, its draft text and where the popup is placed in the workspace. */
  private final case class ValueEdit(path: BeNodePath, draft: String, anchor: Point[Double])
}
