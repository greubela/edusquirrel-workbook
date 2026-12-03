package it.evadid.vm.conversion.snapexpression

import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeSequence}
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, BeDefineVariable}
import it.evadid.vm.code.others.BeStartProgram
import it.evadid.vm.code.tree.BeExpressionReference
import it.evadid.vm.code.usage.BeAssignVariable
import it.evadid.vm.conversion.snapxml.SnapXmlText
import it.evadid.vm.types.{BeDataType, BeScope}
import it.evadid.workbook.interactions.programming.state.SnapStateMetaInformation
import it.evadid.workbook.interactions.programming.state.snap.SnapScalaModel

/** Snap's meta information ([[SnapStateMetaInformation]]: the libraries, each variable's type and place, each custom block's types) in
  * a project: one JSON entry of the scene's code-mapping headers, which Snap loads and saves unchanged and shows only
  * with its hidden codification setting. The state keeps the meta information as its attribute; writing XML puts it
  * here ([[withMeta]]), and raw XML is read with what it holds ([[of]]), so a project downloaded, edited in Snap and
  * uploaded again keeps it.
  */
object SnapMetaHeader {
  /** The scene header key of the meta information. */
  val Key = "metaInformation"

  /** Types Snap's meta information keeps: Python's simple types and lists of them. */
  def keeps(dataType: BeDataType): Boolean = dataType match {
    case BeDataType.ListType(element) => keeps(element)
    case _ => Set[BeDataType](BeDataType.Int, BeDataType.Numeric, BeDataType.Boolean, BeDataType.String)(dataType)
  }

  /** The key of a block's types in the meta information: its name, or, for one of several blocks of that name
    * (overloads, which differ in their number of inputs), its name and number of inputs: `draw/1`.
    */
  def functionKey(name: String, arity: Int, overloaded: Boolean): String = if overloaded then s"$name/$arity" else name

  /** The types `meta` keeps for the block `name` of `arity` inputs ([[functionKey]]). */
  def functionTypes(meta: SnapStateMetaInformation, name: String, arity: Int): Option[it.evadid.workbook.interactions.programming.state.FunctionConfig] =
    meta.functions.get(functionKey(name, arity, overloaded = true)).orElse(meta.functions.get(name))

  /** The entry of `meta`: its libraries (by name), variables and blocks. */
  def write(meta: SnapStateMetaInformation): String = upickle.default.write(meta)

  /** The meta information of `json`; a missing, unknown or damaged entry is none, as in projects made in Snap. */
  def read(json: String): Option[SnapStateMetaInformation] =
    scala.util.Try(upickle.default.read[SnapStateMetaInformation](json)).toOption

  /** The meta information a project's scene header holds. */
  def of(document: SnapScalaModel.Document): Option[SnapStateMetaInformation] =
    document.root.descendants.collectFirst {
      case headers: SnapScalaModel.SnapElement if headers.element.tag == "headers" && headers.element.named(Key).nonEmpty =>
        headers.element.named(Key).head.element.text
    }.flatMap(read)

  /** `document` with `meta`'s libraries, variables and blocks as its scenes' header entry, replacing an earlier one. */
  def withMeta(document: SnapScalaModel.Document, meta: SnapStateMetaInformation): SnapScalaModel.Document = {
    val entry = SnapScalaModel.classify(SnapScalaModel.Element(Key, children = Vector(SnapScalaModel.Text(SnapXmlText.escape(write(meta))))))
    def headers(existing: Vector[SnapScalaModel.Node]) = SnapScalaModel.classify(SnapScalaModel.Element("headers",
      children = existing.filterNot {
        case child: SnapScalaModel.SnapElement => child.element.tag == Key
        case _ => false
      } :+ entry))
    document.transform { node =>
      if node.element.tag != "scene" then node
      else {
        val children = node.element.children
        val updated = if children.exists { case child: SnapScalaModel.SnapElement => child.element.tag == "headers"; case _ => false } then
          children.map {
            case child: SnapScalaModel.SnapElement if child.element.tag == "headers" => headers(child.element.children)
            case other => other
          }
        else headers(Vector.empty) +: children
        SnapScalaModel.classify(node.element.copy(children = updated))
      }
    }
  }

  /** The value a variable of `dataType` starts with before its first assignment, as Snap starts every variable with
    * a value: `False` for `bool`, `""` for `str`, else `0`.
    */
  def defaultLiteral(dataType: BeDataType): String = dataType match {
    case BeDataType.Boolean => "False"
    case BeDataType.String => "\"\""
    case _ => "0"
  }

  /** The program's variables (those of startup and detached scripts), in order, with their types. */
  def programVariables(program: BeExpression): Seq[(String, BeDataType)] = variableTypes(program match {
    case BeStartProgram(Some(sequence)) => sequence.body
    case BeStartProgram(None) => Nil
    case sequence: BeSequence => sequence.body
    case other => Seq(other)
  })

  /** The variables `statements` declare, assign or count with, in order, with their type; nested function and class
    * definitions own theirs, but detached scripts (Snap's loose scripts) belong to the program, as in Snap. A name
    * whose variables have different types (`int step` in one branch, `double step` in another) has no single type.
    */
  def variableTypes(statements: Seq[BeExpression]): Seq[(String, BeDataType)] = {
    def children(node: BeExpression): Seq[BeExpression] = node.structureInfo.getChildren(false, BeScope.GlobalScope())
      .collect { case BeExpressionReference(_, child) => child }
    def variables(node: BeExpression): Seq[BeDefineVariable] = node match {
      case definition: BeDefineFunction if BeProgram.isUnusedCode(definition) => definition.body.body.flatMap(variables)
      case _: BeDefineFunction | _: BeDefineClass => Nil
      case variable: BeDefineVariable => variable +: variable.initValue.toSeq.flatMap(variables)
      case BeAssignVariable(target, value) => target +: variables(value)
      case loop: BeFor => loop.variable +: children(loop).flatMap(variables)
      case loop: it.evadid.vm.code.controlStructures.BeForEach => loop.variable +: children(loop).flatMap(variables)
      case other => children(other).flatMap(variables)
    }
    val typed = statements.flatMap(variables).map(variable => SnapControlFlow.variableName(variable) -> variable.variableType)
    val types = typed.groupMap(_._1)(_._2).view.mapValues(_.distinct).toMap
    typed.distinctBy(_._1).filter((name, _) => types(name).size == 1)
  }
}
