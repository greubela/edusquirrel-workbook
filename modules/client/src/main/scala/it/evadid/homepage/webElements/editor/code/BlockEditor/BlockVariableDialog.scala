package it.evadid.homepage.webElements.editor.code.BlockEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.geometry.{Bounds, Point}
import it.evadid.vm.BeProgram
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.editing.{BeFocus, BeNodePath, BeProgramStructure}

/** The popup completing a variable block: a dropped "new variable" asks for name and type and starts with the
  * type's default value; a dropped "set variable" and a clicked assignment target choose among the variables the
  * focused body knows. Applying replaces the program in `program`; any change of the program closes the popup.
  */
final class BlockVariableDialog(program: Var[BeProgram], focus: Signal[BeFocus], labels: BlockEditorLabels, workspace: BlockWorkspace) {
  import BlockVariableDialog.*

  private val texts = labels.structure
  private val request = Var(Option.empty[Request])

  /** A dropped variable block at a point of the drawing. */
  val declare: Observer[(VariableBlock, Placement, Point[Double])] = Observer { (kind, placement, point) =>
    val anchor = workspace.workspacePosition(point)
    request.set(Some(kind match {
      case VariableBlock.New => Request.Create(placement, anchor, "", BeProgramStructure.offeredTypes.head)
      case VariableBlock.Set => Request.Choose(Target.Place(placement), anchor, None)
    }))
  }

  /** A clicked assignment target. */
  val retarget: Observer[(BeNodePath, Bounds[Double])] = Observer { (path, bounds) =>
    request.set(Some(Request.Choose(Target.Assignment(path), workspace.workspacePosition(Point(bounds.startX, bounds.endY)), None)))
  }

  /** The program with the request applied, or why it cannot be applied yet. */
  private def result(current: BeProgram, at: BeFocus, open: Request): Either[String, BeProgram] = open match {
    case Request.Create(placement, _, name, dataType) =>
      BeProgramStructure.newVariable(current, at, name, dataType).flatMap(placement.place(current, _))
    case Request.Choose(target, _, chosen) =>
      chosen.orElse(BeProgramStructure.knownVariables(current, at).headOption).toRight("none").flatMap { variable =>
        target match {
          case Target.Place(placement) => placement.place(current, BeProgramStructure.assignment(variable))
          case Target.Assignment(path) => BeProgramStructure.retarget(current, path, variable)
        }
      }
  }

  private val outcome = program.signal.combineWith(focus, request.signal).map((current, at, open) => open.map(result(current, at, _)))

  def popup: Seq[Modifier[HtmlElement]] = Seq(
    program.signal.changes --> (_ => request.set(None)),
    child.maybe <-- request.signal.map(_.map(open => open.getClass -> open.anchor)).distinct.map(_.map((_, anchor) => element(anchor)))
  )

  private val commit: Observer[Option[Either[String, BeProgram]]] = Observer(_.flatMap(_.toOption).foreach(program.set))

  private def element(anchor: Point[Double]): Element = {
    val known = program.signal.combineWith(focus).map(BeProgramStructure.knownVariables)
    val error = request.signal.combineWith(outcome, known).map {
      case (Some(Request.Create(_, _, name, _)), Some(Left("taken")), _) if name.trim.nonEmpty => Some(texts.nameTaken)
      case (Some(Request.Create(_, _, name, _)), Some(Left(_)), _) if name.trim.nonEmpty => Some(texts.nameInvalid)
      case (Some(Request.Choose(_, _, _)), _, variables) if variables.isEmpty => Some(texts.noVariables)
      case _ => None
    }
    div(
      cls := "block-editor__popup block-editor__variable-popup", role := "dialog",
      aria.label <-- request.signal.map(_.exists(_.isInstanceOf[Request.Create])).flatMapSwitch(if _ then texts.newVariable else texts.setVariable),
      styleAttr := s"left: ${anchor.x}px; top: ${anchor.y + 4}px",
      onPointerDown --> (_.stopPropagation()),
      onKeyDown.filter(_.key == "Escape") --> (_ => request.set(None)),
      child <-- request.signal.map(_.map(_.isInstanceOf[Request.Create]).getOrElse(false)).distinct.map {
        case true => div(
          label(cls := "block-editor__popup-label", span(child.text <-- texts.name),
            input(typ := "text", cls := "block-editor__popup-input block-editor__variable-name",
              onMountCallback(context => context.thisNode.ref.focus()),
              onInput.mapToValue --> (name => request.update(_.map {
                case create: Request.Create => create.copy(name = name)
                case other => other
              })),
              onKeyDown.filter(_.key == "Enter").preventDefault.compose(_.sample(outcome)) --> commit)),
          label(cls := "block-editor__popup-label", span(child.text <-- texts.dataType),
            select(cls := "block-editor__variable-type",
              BeProgramStructure.offeredTypes.map(dataType => option(value := BeProgramStructure.typeName(dataType), BeProgramStructure.typeName(dataType))),
              onChange.mapToValue --> (chosen => request.update(_.map {
                case create: Request.Create => BeProgramStructure.offeredTypes.find(BeProgramStructure.typeName(_) == chosen)
                  .fold(create)(dataType => create.copy(dataType = dataType))
                case other => other
              })))))
        case false => label(cls := "block-editor__popup-label", span(child.text <-- texts.variable),
          select(cls := "block-editor__variable-choice",
            children <-- known.map(_.map(variable => option(value := variable.name.spelling(),
              s"${variable.name.spelling()}: ${BeProgramStructure.typeName(variable.variableType)}"))),
            onMountCallback(context => context.thisNode.ref.focus()),
            onChange.mapToValue.compose(_.withCurrentValueOf(known)) --> ((chosen, variables) => request.update(_.map {
              case choose: Request.Choose => choose.copy(chosen = variables.find(_.name.spelling() == chosen))
              case other => other
            }))))
      },
      p(cls := "block-editor__popup-error", role := "alert", child.text <-- error.flatMapSwitch(_.getOrElse(Val("")))),
      div(cls := "block-editor__popup-actions",
        button(typ := "button", cls := "block-editor__popup-apply", disabled <-- outcome.map(!_.exists(_.isRight)),
          child.text <-- request.signal.map(_.exists(_.isInstanceOf[Request.Create])).flatMapSwitch(if _ then texts.create else labels.apply),
          onClick.compose(_.sample(outcome)) --> commit),
        button(typ := "button", cls := "block-editor__popup-cancel", child.text <-- labels.cancel,
          onClick --> (_ => request.set(None))))
    )
  }
}

object BlockVariableDialog {
  /** What a chosen variable is used for: a new assignment placed after a drop, or an existing assignment. */
  private enum Target {
    case Place(placement: Placement)
    case Assignment(path: BeNodePath)
  }

  private enum Request {
    case Create(placement: Placement, anchor: Point[Double], name: String, dataType: it.evadid.vm.types.BeDataType)
    case Choose(target: Target, anchor: Point[Double], chosen: Option[BeDefineVariable])

    def anchor: Point[Double]
  }
}
