package it.evadid.workbook.interactions.programming.state.snap

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeDefineFunction
import it.evadid.vm.conversion.snapexpression.SnapCustomBlockRules
import it.evadid.vm.conversion.snapmodelxml.SnapModelToXml.toXml
import it.evadid.workbook.interactions.programming.state.snap.SnapNodes.{element, emptyElement, text}
import it.evadid.vm.modules.{BeModule, BeModules}
import it.evadid.vm.simulation.data.{DataLibraries, DataWorld}
import it.evadid.workbook.interactions.programming.state.snap.SnapVocabulary.{BlockCategory, BlockType}

/**
 * Predefined Snap custom blocks for a module's functions.
 *
 * Snap has no static methods, so a module function is a global custom block whose definition works on a
 * project variable holding the module's data (so the blocks also run inside Snap). The block's spec
 * identifies it: reading Snap XML binds its calls to the module function, exactly like `NumberList.get`
 * in Python and Java, and ignores its definition and data variable; writing Snap XML adds both whenever
 * the program calls the module. Positions count from 0, as in Python and Java.
 */
object SnapModuleBlocks {
  final case class ModuleBlock(module: BeModule[?], method: String, spec: String, blockType: BlockType,
      slotTypes: List[String], body: Vector[SnapScalaModel.Node]) {
    /** Palette id, e.g. `NumberList.get`: listed among a palette's selectors to offer the block. */
    def id: String = s"${module.name}.$method"

    def definition: BeDefineFunction = module.library.methods.find(DataLibraries.methodName(_) == method)
      .getOrElse(throw IllegalStateException(s"${module.name} has no function $method"))

    /** The `s` of a call, which must equal the definition's `blockSpec()`. */
    def blockSpec: String = SnapCustomBlockRules.blockSpec(spec, name => slotTypes.lift(slotNames.indexOf(name)).getOrElse("%s"))

    def slotNames: List[String] = SnapCustomBlockRules.slotNames(spec)

    /** The name Snap readers give the block's function (all label words). */
    def pythonName: String = SnapTurtleCatalog.pythonNameFromCustomSpec(spec)

    /** The block's `<block-definition>` in a project or library. */
    def definitionNode: SnapScalaModel.SnapElement =
      element("block-definition", "s" -> spec, "type" -> blockType.xml, "category" -> BlockCategory.Lists.xml)(
        element("comment", "w" -> "200", "collapsed" -> "false")(text(Comment)*), element("header")(), element("code")(),
        element("translations")(), element("inputs")(slotTypes.map(slotType => element("input", "type" -> slotType)())*),
        element("script")(body*))
  }

  /** The project variable the number-list blocks read and change. */
  val NumberListVariable = "number list"

  private val Comment = "Positions count from 0, as in Python and Java."

  private def variable(name: String) = emptyElement("block", "var" -> name)
  private def literal(value: String) = element("l")(text(value)*)
  private def block(selector: String)(inputs: SnapScalaModel.Node*) = element("block", "s" -> selector)(inputs*)
  private def position(slot: String) = block("reportVariadicSum")(element("list")(variable(slot), literal("1")))
  private val list = variable(NumberListVariable)
  private def item(slot: String) = block("reportListItem")(position(slot), list)
  private def replace(slot: String, value: SnapScalaModel.Node) = block("doReplaceInList")(position(slot), list, value)

  val numberList: List[ModuleBlock] = List(
    ModuleBlock(BeModules.NumberList, "get", "item %'index' of number list", BlockType.Reporter, List("%n"),
      Vector(block("doReport")(item("index")))),
    ModuleBlock(BeModules.NumberList, "set", "set item %'index' of number list to %'value'", BlockType.Command, List("%n", "%n"),
      Vector(replace("index", variable("value")))),
    ModuleBlock(BeModules.NumberList, "swap", "swap items %'first' and %'second' of number list", BlockType.Command, List("%n", "%n"),
      Vector(block("doDeclareVariables")(element("list")(literal("kept"))), block("doSetVar")(literal("kept"), item("first")),
        replace("first", item("second")), replace("second", variable("kept")))),
    ModuleBlock(BeModules.NumberList, "length", "length of number list", BlockType.Reporter, Nil,
      Vector(block("doReport")(block("reportListAttribute")(element("l")(element("option")(text("length")*)), list)))))

  val all: List[ModuleBlock] = numberList

  def byId(id: String): Option[ModuleBlock] = all.find(_.id == id)

  /** The block of a module function, e.g. for a parsed `NumberList.swap` call. */
  def of(definition: BeDefineFunction): Option[ModuleBlock] =
    BeModules.of(definition).flatMap(module => all.find(block => block.module == module && block.method == DataLibraries.methodName(definition)))

  /** The block a Snap custom-block spec or definition spec names, by its label words and slot count. */
  def bySpec(spec: String): Option[ModuleBlock] = byName(SnapTurtleCatalog.pythonNameFromCustomSpec(spec), SnapCustomBlockRules.slotNames(spec).size)

  def byName(pythonName: String, arity: Int): Option[ModuleBlock] =
    all.find(block => block.pythonName == pythonName && block.slotNames.size == arity)

  def isDataVariable(name: String): Boolean = name.trim == NumberListVariable

  /** Blocks a written project needs: every block of each module the program calls. */
  def requiredBy(expression: BeExpression): List[ModuleBlock] =
    all.filter(block => expression.moduleCalls(block.module).nonEmpty)

  /** The project variables `blocks` read: the number list's data. */
  def variableNodes(blocks: Seq[ModuleBlock], world: DataWorld = DataWorld()): Vector[SnapScalaModel.SnapElement] =
    Option.when(blocks.exists(_.module == BeModules.NumberList))(element("variable", "name" -> NumberListVariable)(
      element("list", "struct" -> "atomic")(text(world.list.mkString(","))*))).toVector

  /** A Snap blocks library (as Snap's "Import…" reads it) with `blocks` and their data variable. */
  def libraryXml(blocks: Seq[ModuleBlock], world: DataWorld = DataWorld()): String =
    element("blocks", "app" -> "TurtleStitch 2.11, http://www.turtlestitch.org", "version" -> "2")(
      (blocks.map(_.definitionNode) :+ element("variables")(variableNodes(blocks, world)*))*).toXml
}
