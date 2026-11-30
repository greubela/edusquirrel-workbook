package it.evadid.vm.conversion.snapexpression

import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.BeDataType
import it.evadid.workbook.interactions.programming.state.{FunctionConfig, SnapStateMetaInformation, VariableConfig, VariablePosition}
import it.evadid.workbook.interactions.programming.state.snap.{SnapScalaModel, SnapTurtleCatalog}

/** The type headers of Snap states saved before meta information, read only for those states (the codec's requested
  * exception to the persisted-data policy): the scene header `variables` held `name: type` lines, `global` marking the
  * program's own variables, and a block's `<header>` started with its signature (`def koch(laenge: float, tiefe: int):`)
  * followed by its own variables' lines. Types were spelled as in Python.
  */
object SnapLegacyHeaders {
  private val spellings: Seq[(BeDataType, String)] =
    Seq(BeDataType.Int -> "int", BeDataType.Numeric -> "float", BeDataType.Boolean -> "bool", BeDataType.String -> "str")
  private val ListSpelling = "list\\[(.+)\\]".r
  private def dataType(spelling: String): Option[BeDataType] = spelling.trim match {
    case ListSpelling(item) => dataType(item).map(BeDataType.ListType(_))
    case name => spellings.collectFirst { case (dataType, `name`) => dataType }
  }

  private val identifier = "[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)*"
  private val typeSpelling = "[A-Za-z_][A-Za-z0-9_\\[\\]]*"
  private val Signature = (s"\\s*def\\s+($identifier)\\s*\\((.*)\\)\\s*(?:->\\s*($typeSpelling)\\s*)?:\\s*").r
  private val Typed = (s"\\s*($identifier)\\s*:\\s*($typeSpelling)\\s*").r
  private val GlobalPrefix = "global "

  private def typed(entries: Seq[String]): Map[String, BeDataType] =
    entries.collect { case Typed(name, spelled) => dataType(spelled).map(name -> _) }.flatten.toMap

  /** The meta information `document`'s legacy headers held, with `dependencies`. */
  def metaInformation(document: SnapScalaModel.Document, dependencies: Set[BeDependency]): SnapStateMetaInformation = {
    val elements = document.root.descendants
    val lines = elements.filter(_.element.tag == "headers").flatMap(_.element.named("variables")).flatMap(_.element.text.split("[\r\n]+"))
      .map(_.trim).filter(_.nonEmpty)
    val variables = lines.flatMap { line =>
      val global = line.startsWith(GlobalPrefix)
      val entry = line.stripPrefix(GlobalPrefix).trim
      val name = entry.split(":").head.trim
      Option.when(name.nonEmpty)(name -> VariableConfig(BeEntityName.fromCodeString(name),
        typed(Seq(entry)).getOrElse(name, BeDataType.AnyType),
        if global then VariablePosition.Program else VariablePosition.LocalOf(BeEntityName.fromCodeString("main"))))
    }.toMap
    val functions = elements.filter(_.element.tag == "block-definition").flatMap { definition =>
      definition.element.attribute("s").zip(definition.element.named("header").headOption.map(_.element.text)).flatMap { (spec, header) =>
        header.split("[\r\n]+").toSeq.filter(_.trim.nonEmpty) match {
          case Signature(_, parameters, result) +: own =>
            Some(SnapTurtleCatalog.pythonNameFromCustomSpec(spec) ->
              FunctionConfig(typed(parameters.split(",").toSeq), Option(result).flatMap(dataType), typed(own)))
          case _ => None
        }
      }
    }.toMap
    SnapStateMetaInformation(dependencies, variables, functions)
  }
}
