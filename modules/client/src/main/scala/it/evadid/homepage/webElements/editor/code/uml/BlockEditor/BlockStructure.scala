package it.evadid.homepage.webElements.editor.code.uml.BlockEditor

import com.raquo.laminar.api.L.{label as labelTag, *}
import it.evadid.core.datastructures.uml.{UmlClass, UmlEntityKey}
import it.evadid.homepage.webElements.editor.code.uml.{UmlAction, UmlStructure, UmlStructureDialog}
import it.evadid.vm.BeProgram
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.editing.{BeFocus, BeProgramStructure}
import it.evadid.vm.structure.BeUmlDiagram
import it.evadid.vm.types.BeDataType

/** The block editor's [[UmlStructure]]: dialogs adding classes, functions, methods (typed parameters, result) and
  * attributes to the language-neutral program ([[BeProgramStructure]]), and renaming and deleting classes. An added
  * function or method becomes the `focus` the workspace edits.
  */
final class BlockStructure(program: Var[BeProgram], focus: Var[BeFocus], labels: BlockStructureLabels, cancel: Signal[String])
  extends UmlStructure {

  private val form = Var(Option.empty[BlockStructureForm])

  /** The program and focus with the form applied, or why it cannot be applied yet. */
  private def result(current: BeProgram, open: BlockStructureForm): Either[String, (BeProgram, Option[BeFocus])] = open match {
    case BlockStructureForm.AddClass(name) => BeProgramStructure.addClass(current, name).map(_ -> None)
    case BlockStructureForm.AddFunction(owner, name, parameters, result) =>
      val names = parameters.map(_._1.trim)
      for {
        variables <- parameters.foldRight(Right(Nil): Either[String, List[BeDefineVariable]]) { case ((parameter, dataType), done) =>
          BeProgramStructure.validName(parameter, Nil).flatMap(entity => done.map(BeDefineVariable(entity, dataType) :: _))
        }
        _ <- Either.cond(names.distinct.size == names.size, (), "taken")
        added <- BeProgramStructure.addFunction(current, owner, name, variables, result)
      } yield added._1 -> Some(added._2)
    case BlockStructureForm.AddAttribute(owner, name, dataType) => BeProgramStructure.addAttribute(current, owner, name, dataType).map(_ -> None)
  }

  private val outcome = program.signal.combineWith(form.signal).map((current, open) => open.map(result(current, _)))

  private val commit: Observer[Option[Either[String, (BeProgram, Option[BeFocus])]]] = Observer(_.flatMap(_.toOption).foreach { (edited, opened) =>
    form.set(None)
    program.set(edited)
    opened.foreach(focus.set)
  })

  override def addClass: UmlAction = UmlAction(labels.addClass, () => form.set(Some(BlockStructureForm.AddClass(""))))

  override def addMembers(umlClass: UmlClass): Seq[UmlAction] =
    if umlClass.name == BeUmlDiagram.programBox then
      Seq(UmlAction(labels.addFunction, () => form.set(Some(BlockStructureForm.AddFunction(None, "", Nil, None)))))
    else BeUmlDiagram.classPath(program.now(), umlClass.name).toSeq.flatMap(path => Seq(
      UmlAction(labels.addMethod, () => form.set(Some(BlockStructureForm.AddFunction(Some(path), "", Nil, None)))),
      UmlAction(labels.addAttribute, () => form.set(Some(BlockStructureForm.AddAttribute(path, "", BeProgramStructure.offeredTypes.head))))))

  override def editsClass(umlClass: UmlClass): Boolean = umlClass.name != BeUmlDiagram.programBox

  override def renameClass(umlClass: UmlClass, name: String): Option[UmlEntityKey] = (for {
    path <- BeUmlDiagram.classPath(program.now(), umlClass.name)
    renamed <- BeProgramStructure.renameClass(program.now(), path, name).toOption
    key <- BeUmlDiagram(renamed).classes.find(_.name == name).map(_.key)
  } yield renamed -> key).map { (renamed, key) =>
    program.set(renamed)
    key
  }

  override def deleteClass(umlClass: UmlClass): Unit = for {
    path <- BeUmlDiagram.classPath(program.now(), umlClass.name)
    deleted <- BeProgramStructure.deleteClass(program.now(), path).toOption
  } program.set(deleted)

  private def update(change: PartialFunction[BlockStructureForm, BlockStructureForm]): Unit =
    form.update(_.map(open => change.applyOrElse(open, identity[BlockStructureForm])))

  private def typeSelect(initial: BeDataType, change: BeDataType => Unit, modifiers: Modifier[Select]*): Element =
    select(cls := "block-editor__type-select",
      BeProgramStructure.offeredTypes.map(dataType => option(value := BeProgramStructure.typeName(dataType),
        BeProgramStructure.typeName(dataType), selected := dataType == initial)),
      onChange.mapToValue --> (chosen => BeProgramStructure.offeredTypes.find(BeProgramStructure.typeName(_) == chosen).foreach(change)),
      modifiers)

  private def nameField(initial: String): Element = labelTag(cls := "java-function-editor__field", span(child.text <-- labels.name),
    input(typ := "text", cls := "block-editor__structure-name", value := initial,
      onMountCallback(context => context.thisNode.ref.focus()),
      onInput.mapToValue --> (name => update {
        case open: BlockStructureForm.AddClass => open.copy(name = name)
        case open: BlockStructureForm.AddFunction => open.copy(name = name)
        case open: BlockStructureForm.AddAttribute => open.copy(name = name)
      }),
      onKeyDown.filter(_.key == "Enter").preventDefault.compose(_.sample(outcome)) --> commit))

  private def parameterRows(parameters: List[(String, BeDataType)]): Seq[Element] = parameters.zipWithIndex.map { case ((name, dataType), index) =>
    def changed(next: (String, BeDataType) => (String, BeDataType)): Unit = update { case open: BlockStructureForm.AddFunction =>
      open.copy(parameters = open.parameters.updated(index, next.tupled(open.parameters(index))))
    }
    div(cls := "block-editor__parameter",
      input(typ := "text", cls := "java-function-editor__field-input", value := name, aria.label <-- labels.name,
        onInput.mapToValue --> (text => changed((_, dataType) => text -> dataType))),
      typeSelect(dataType, chosen => changed((name, _) => name -> chosen)),
      button(typ := "button", cls := "java-function-editor__button", child.text <-- labels.removeParameter,
        onClick --> (_ => update { case open: BlockStructureForm.AddFunction => open.copy(parameters = open.parameters.patch(index, Nil, 1)) })))
  }

  private def functionFields(open: BlockStructureForm.AddFunction): Seq[Element] = Seq(
    fieldSet(cls := "block-editor__parameters",
      legend(child.text <-- labels.parameters),
      // The rows are drawn again when one is added or removed; their texts live in the form.
      children <-- form.signal.map(_.collect { case function: BlockStructureForm.AddFunction => function.parameters.size }).distinct
        .map(_ => form.now().collect { case function: BlockStructureForm.AddFunction => parameterRows(function.parameters) }.getOrElse(Nil)),
      button(typ := "button", cls := "java-function-editor__button block-editor__add-parameter", child.text <-- labels.addParameter,
        onClick --> (_ => update { case function: BlockStructureForm.AddFunction =>
          function.copy(parameters = function.parameters :+ (s"p${function.parameters.size + 1}" -> BeProgramStructure.offeredTypes.head)) }))),
    labelTag(cls := "java-function-editor__field", span(child.text <-- labels.result),
      select(cls := "block-editor__type-select block-editor__result-type",
        option(value := "", child.text <-- labels.noResult, selected := open.result.isEmpty),
        BeProgramStructure.offeredTypes.map(dataType => option(value := BeProgramStructure.typeName(dataType),
          BeProgramStructure.typeName(dataType), selected := open.result.contains(dataType))),
        onChange.mapToValue --> (chosen => update { case function: BlockStructureForm.AddFunction =>
          function.copy(result = BeProgramStructure.offeredTypes.find(BeProgramStructure.typeName(_) == chosen)) }))))

  private def render(open: BlockStructureForm): Element = {
    val caption = open match {
      case BlockStructureForm.AddClass(_) => labels.addClass
      case BlockStructureForm.AddFunction(None, _, _, _) => labels.addFunction
      case BlockStructureForm.AddFunction(Some(_), _, _, _) => labels.addMethod
      case BlockStructureForm.AddAttribute(_, _, _) => labels.addAttribute
    }
    val fields = nameField(open.name) +: (open match {
      case function: BlockStructureForm.AddFunction => functionFields(function)
      case attribute: BlockStructureForm.AddAttribute => Seq(labelTag(cls := "java-function-editor__field", span(child.text <-- labels.dataType),
        typeSelect(attribute.dataType, chosen => update { case draft: BlockStructureForm.AddAttribute => draft.copy(dataType = chosen) })))
      case BlockStructureForm.AddClass(_) => Nil
    })
    val error = form.signal.combineWith(outcome).map {
      case (Some(draft), Some(Left(reason))) if draft.name.trim.nonEmpty => Some(if reason == "taken" then labels.nameTaken else labels.nameInvalid)
      case _ => None
    }.flatMapSwitch(_.getOrElse(Val("")))
    val confirmed = new EventBus[Unit]
    UmlStructureDialog(caption, div(cls := "java-function-editor__dialog-fields", fields, confirmed.events.sample(outcome) --> commit),
      error, labels.create, cancel, confirmed.writer, () => form.set(None), confirmDisabled = outcome.map(!_.exists(_.isRight)))
  }

  override val dialog: Modifier[HtmlElement] =
    child.maybe <-- form.signal.distinctBy(_.map(open => (open.getClass, open.addsTo))).map(_.map(render))
}
