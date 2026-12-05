package it.evadid.vm.conversion.snapexpression

import it.evadid.vm.conversion.turtlestitchexpression.TurtleStitchModelMapper
import it.evadid.vm.conversion.snapcode.SnapDefinitionLowering
import it.evadid.workbook.interactions.programming.state.SnapStateMetaInformation
import it.evadid.workbook.interactions.programming.state.snap.{SnapScalaModel, SnapTurtleCatalog}

/** In Snap, a custom block's script variable hides a project variable of its name; Python and Java cannot show a local
  * that hides a program variable, and variables are known by name. So a script variable named like a program variable
  * (a project variable the meta information does not place in a function, e.g. one added in Snap) is renamed in its
  * block, `k` to `k2`, in the project and in the meta information, before the project is read.
  */
object SnapNameConflicts {
  private val firstSlotVariables = Set("doSetVar", "doChangeVar", "doFor", "doForEach", "doShowVar", "doHideVar")

  def resolved(model: SnapScalaModel.Document, meta: SnapStateMetaInformation): (SnapScalaModel.Document, SnapStateMetaInformation) = {
    val project = TurtleStitchModelMapper.toProject(model)
    val program = SnapMetaHeader.globalVariables(project, meta)
    val renames = project.customDefinitions.flatMap { definition =>
      val declared = SnapDefinitionLowering.ownNames(definition) -- SnapTurtleCatalog.inputNamesFromSpec(definition.spec)
      val taken = project.variables.map(_.name.trim).toSet ++ SnapDefinitionLowering.ownNames(definition)
      val conflicts = declared.intersect(program).toSeq.sorted
      val fresh = conflicts.foldLeft(Map.empty[String, String]) { (chosen, name) =>
        val used = taken ++ chosen.values
        chosen.updated(name, Iterator.from(2).map(index => s"$name$index").find(candidate => !used(candidate)).get)
      }
      Option.when(fresh.nonEmpty)(definition.spec -> fresh)
    }.toMap
    if renames.isEmpty then (model, meta)
    else {
      val edited = model.transform { node =>
        node.element.attribute("s").filter(_ => node.element.tag == "block-definition").flatMap(renames.get) match {
          case Some(names) => SnapScalaModel.classify(node.element.copy(children = node.element.children.map(child => declarations(child, names))))
          case None => node
        }
      }
      val functions = meta.functions.map { (name, config) =>
        project.customDefinitions.find(definition => SnapTurtleCatalog.pythonNameFromCustomSpec(definition.spec) == name)
          .flatMap(definition => renames.get(definition.spec)).fold(name -> config)(names =>
            name -> config.copy(variables = config.variables.map((variable, dataType) => names.getOrElse(variable, variable) -> dataType)))
      }
      (edited, meta.copy(functions = functions))
    }
  }

  /** `node` of a renamed block's definition, its variable slots and declarations using the new names. */
  private def declarations(node: SnapScalaModel.Node, names: Map[String, String]): SnapScalaModel.Node = node match {
    case element: SnapScalaModel.SnapElement =>
      val inner = element.element
      val selector = inner.attribute("s")
      val withVariable = inner.attribute("var").flatMap(names.get).fold(inner)(name => inner.withAttribute("var", name))
      val elements = withVariable.children.collect { case child: SnapScalaModel.SnapElement => child }
      val children = withVariable.children.map {
        // A setter's, loop's or watcher's first slot names its variable; a declaration's list items are names.
        case slot: SnapScalaModel.SnapElement if slot.element.tag == "l" && names.contains(slot.element.text) &&
            selector.exists(firstSlotVariables) && elements.headOption.contains(slot) =>
          SnapScalaModel.classify(slot.element.copy(children = Vector(SnapScalaModel.Text(names(slot.element.text)))))
        case list: SnapScalaModel.SnapElement if list.element.tag == "list" && selector.contains("doDeclareVariables") =>
          SnapScalaModel.classify(list.element.copy(children = list.element.children.map {
            case item: SnapScalaModel.SnapElement if item.element.tag == "l" && names.contains(item.element.text) =>
              SnapScalaModel.classify(item.element.copy(children = Vector(SnapScalaModel.Text(names(item.element.text)))))
            case other => other
          }))
        case child => declarations(child, names)
      }
      SnapScalaModel.classify(withVariable.copy(children = children))
    case other => other
  }
}
