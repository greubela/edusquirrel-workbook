package it.evadid.homepage.webElements.editor.code.BlockEditor

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.uml.{UmlClass, UmlEntityKey}
import it.evadid.homepage.webElements.editor.code.ComponentEditor.UmlStructureSelector
import it.evadid.vm.BeProgram
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.editing.{BeFocus, BeNodePath, BeProgramStructure}
import it.evadid.vm.structure.BeUmlDiagram
import it.evadid.vm.types.BeDataType

/** The program's class diagram ([[BeUmlDiagram]]) for Eva's class diagram tab: choosing `main`, a function or a
  * method sets `focus`, which the block workspace edits; its forms add classes, functions, methods and attributes.
  * `current` is the focus as it exists in the program.
  */
final class BlockStructurePanel(program: Var[BeProgram], focus: Var[BeFocus], current: Signal[BeFocus], labels: BlockEditorLabels) {
  import BlockStructurePanel.*

  private val texts = labels.structure
  private val form = Var(Option.empty[Form])

  private val choose: Observer[UmlEntityKey] = Observer(key => BeUmlDiagram.focus(program.now(), key).foreach(focus.set))

  /** The program and focus with the form applied, or why it cannot be applied yet. */
  private def result(current: BeProgram, open: Form): Either[String, (BeProgram, Option[BeFocus])] = open match {
    case Form.AddClass(name) => BeProgramStructure.addClass(current, name).map(_ -> None)
    case Form.AddFunction(owner, name, parameters, result) =>
      val defined = parameters.map((parameter, dataType) => BeProgramStructure.validName(parameter, Nil).map(BeDefineVariable(_, dataType)))
      val names = parameters.map(_._1.trim)
      for {
        variables <- defined.foldRight(Right(Nil): Either[String, List[BeDefineVariable]])((next, done) => next.flatMap(v => done.map(v :: _)))
        _ <- Either.cond(names.distinct.size == names.size, (), "taken")
        added <- BeProgramStructure.addFunction(current, owner, name, variables, result)
      } yield added._1 -> Some(added._2)
    case Form.AddAttribute(owner, name, dataType) => BeProgramStructure.addAttribute(current, owner, name, dataType).map(_ -> None)
  }

  private val outcome = program.signal.combineWith(form.signal).map((current, open) => open.map(result(current, _)))

  private val commit: Observer[Option[Either[String, (BeProgram, Option[BeFocus])]]] = Observer(_.flatMap(_.toOption).foreach { (edited, opened) =>
    form.set(None)
    program.set(edited)
    opened.foreach(focus.set)
  })

  private def actionButton(text: Signal[String], open: => Form, modifiers: Modifier[Button]*): Button =
    button(typ := "button", cls := "java-function-editor__button", child.text <-- text, onClick --> (_ => form.set(Some(open))), modifiers)

  private def footer(umlClass: UmlClass): Modifier[HtmlElement] =
    if umlClass.name == BeUmlDiagram.programBox then actionButton(texts.addFunction, Form.AddFunction(None, "", Nil, None))
    else div(children <-- program.signal.map(BeUmlDiagram.classPath(_, umlClass.name)).map(_.toSeq.flatMap(path => Seq(
      actionButton(texts.addMethod, Form.AddFunction(Some(path), "", Nil, None)),
      actionButton(texts.addAttribute, Form.AddAttribute(path, "", BeProgramStructure.offeredTypes.head))))))

  private def typeSelect(initial: BeDataType, change: BeDataType => Unit): Element =
    select(cls := "block-editor__type-select",
      BeProgramStructure.offeredTypes.map(dataType => option(value := BeProgramStructure.typeName(dataType),
        BeProgramStructure.typeName(dataType), selected := dataType == initial)),
      onChange.mapToValue --> (chosen => BeProgramStructure.offeredTypes.find(BeProgramStructure.typeName(_) == chosen).foreach(change)))

  private def update(change: PartialFunction[Form, Form]): Unit = form.update(_.map(open => change.applyOrElse(open, identity[Form])))

  private def nameField: Element = label(cls := "block-editor__popup-label", span(child.text <-- texts.name),
    input(typ := "text", cls := "block-editor__popup-input block-editor__structure-name",
      onMountCallback(context => context.thisNode.ref.focus()),
      onInput.mapToValue --> (name => update {
        case open: Form.AddClass => open.copy(name = name)
        case open: Form.AddFunction => open.copy(name = name)
        case open: Form.AddAttribute => open.copy(name = name)
      }),
      onKeyDown.filter(_.key == "Enter").preventDefault.compose(_.sample(outcome)) --> commit))

  private def functionFields(open: Form.AddFunction): Element = div(
    fieldSet(cls := "block-editor__parameters",
      legend(child.text <-- texts.parameters),
      open.parameters.zipWithIndex.map { case ((name, dataType), index) =>
        div(cls := "block-editor__parameter",
          input(typ := "text", cls := "block-editor__popup-input", value := name, aria.label <-- texts.name,
            onInput.mapToValue --> (text => update { case f: Form.AddFunction =>
              f.copy(parameters = f.parameters.updated(index, text -> f.parameters(index)._2)) })),
          typeSelect(dataType, chosen => update { case f: Form.AddFunction =>
            f.copy(parameters = f.parameters.updated(index, f.parameters(index)._1 -> chosen)) }),
          button(typ := "button", cls := "java-function-editor__button", child.text <-- texts.removeParameter,
            onClick --> (_ => update { case f: Form.AddFunction => f.copy(parameters = f.parameters.patch(index, Nil, 1)) })))
      },
      button(typ := "button", cls := "java-function-editor__button block-editor__add-parameter", child.text <-- texts.addParameter,
        onClick --> (_ => update { case f: Form.AddFunction =>
          f.copy(parameters = f.parameters :+ (s"p${f.parameters.size + 1}" -> BeProgramStructure.offeredTypes.head)) }))),
    label(cls := "block-editor__popup-label", span(child.text <-- texts.result),
      select(cls := "block-editor__type-select block-editor__result-type",
        option(value := "", child.text <-- texts.noResult, selected := open.result.isEmpty),
        BeProgramStructure.offeredTypes.map(dataType => option(value := BeProgramStructure.typeName(dataType),
          BeProgramStructure.typeName(dataType), selected := open.result.contains(dataType))),
        onChange.mapToValue --> (chosen => update { case f: Form.AddFunction =>
          f.copy(result = BeProgramStructure.offeredTypes.find(BeProgramStructure.typeName(_) == chosen)) }))))

  private def formElement(kind: FormKind): Element = {
    val error = form.signal.combineWith(outcome).map {
      case (Some(open), Some(Left(reason))) if open.name.trim.nonEmpty => Some(if reason == "taken" then texts.nameTaken else texts.nameInvalid)
      case _ => None
    }
    div(cls := "block-editor__structure-form", role := "group",
      aria.label <-- kind.title(texts),
      strong(child.text <-- kind.title(texts)),
      nameField,
      child.maybe <-- form.signal.map(_.collect { case open: Form.AddAttribute => open.dataType }).distinct.map(_.map(dataType =>
        label(cls := "block-editor__popup-label", span(child.text <-- texts.dataType),
          typeSelect(dataType, chosen => update { case open: Form.AddAttribute => open.copy(dataType = chosen) })))),
      child.maybe <-- form.signal.map(_.collect { case open: Form.AddFunction => open.parameters.size }).distinct.map(_.map(_ =>
        functionFields(form.now().collect { case open: Form.AddFunction => open }.get))),
      p(cls := "block-editor__popup-error", role := "alert", child.text <-- error.flatMapSwitch(_.getOrElse(Val("")))),
      div(cls := "block-editor__popup-actions",
        button(typ := "button", cls := "block-editor__popup-apply block-editor__structure-create",
          disabled <-- outcome.map(!_.exists(_.isRight)), child.text <-- texts.create,
          onClick.compose(_.sample(outcome)) --> commit),
        button(typ := "button", cls := "block-editor__popup-cancel", child.text <-- labels.cancel, onClick --> (_ => form.set(None)))))
  }

  private val diagram = UmlStructureSelector(program.signal.map(BeUmlDiagram(_)),
    program.signal.combineWith(current).map(BeUmlDiagram.key), choose,
    classFooter = footer,
    trailing = actionButton(texts.addClass, Form.AddClass(""), cls := "uml-add-class"),
    labels = texts.uml)

  def element: Element = navTag(cls := "class-diagram-tab block-editor__structure",
    p(cls := "java-function-editor__section-hint", child.text <-- texts.diagramHint),
    diagram.getDomElement(),
    child.maybe <-- form.signal.map(_.map(open => FormKind.of(open) -> open.addsTo)).distinct.map(_.map((kind, _) => formElement(kind))))
}

object BlockStructurePanel {
  private enum Form {
    case AddClass(name: String)
    case AddFunction(owner: Option[BeNodePath], name: String, parameters: List[(String, BeDataType)], result: Option[BeDataType])
    case AddAttribute(owner: BeNodePath, name: String, dataType: BeDataType)

    def name: String

    /** The class the form adds to, if any. */
    def addsTo: Option[BeNodePath] = this match {
      case AddClass(_) => None
      case AddFunction(owner, _, _, _) => owner
      case AddAttribute(owner, _, _) => Some(owner)
    }
  }

  /** Which form is open; its fields stay mounted while it is edited. */
  private enum FormKind {
    case Class, Function, Method, Attribute

    def title(texts: BlockEditorLabels.Structure): Signal[String] = this match {
      case Class => texts.addClass
      case Function => texts.addFunction
      case Method => texts.addMethod
      case Attribute => texts.addAttribute
    }
  }

  private object FormKind {
    def of(form: Form): FormKind = form match {
      case Form.AddClass(_) => Class
      case Form.AddFunction(None, _, _, _) => Function
      case Form.AddFunction(Some(_), _, _, _) => Method
      case Form.AddAttribute(_, _, _) => Attribute
    }
  }
}
