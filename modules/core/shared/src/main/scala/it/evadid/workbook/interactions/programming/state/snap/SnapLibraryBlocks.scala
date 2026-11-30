package it.evadid.workbook.interactions.programming.state.snap

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeIntrinsic
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.conversion.parsed.DefaultDefinitions
import it.evadid.vm.conversion.snapexpression.SnapCustomBlockRules
import it.evadid.vm.conversion.snapxml.SnapXmlText
import it.evadid.vm.modules.TextFunctionality
import it.evadid.workbook.interactions.programming.state.snap.SnapVocabulary.{BlockCategory, BlockType}

/** Custom blocks for shared built-ins that Snap has no primitive for: π, trimming a text and searching one.
  *
  * Like [[SnapModuleBlocks]], a block's spec identifies it. Writing Snap XML adds the definition of each block the
  * program calls; reading binds the block's calls to the built-in and ignores its definition. The definitions use
  * only Snap's primitives, so the blocks also run in Snap.
  */
object SnapLibraryBlocks {
  final case class LibraryBlock(intrinsic: BeIntrinsic, spec: String, blockType: BlockType, slotTypes: List[String], body: String,
      call: List[BeExpression] => BeExpression) {
    def blockSpec: String = SnapCustomBlockRules.blockSpec(spec, name => slotTypes.lift(slotNames.indexOf(name)).getOrElse("%s"))
    def slotNames: List[String] = SnapCustomBlockRules.slotNames(spec)

    def definitionXml: String = {
      val inputs = slotTypes.map(slotType => s"""<input type="$slotType"></input>""").mkString
      s"""<block-definition s="${SnapXmlText.escape(spec)}" type="${blockType.xml}" category="${BlockCategory.Operators.xml}">""" +
        s"""<header></header><code></code><translations></translations><inputs>$inputs</inputs><script>$body</script></block-definition>"""
    }
  }

  private def variable(name: String) = s"""<block var="$name"/>"""
  private def report(value: String) = s"""<block s="doReport">$value</block>"""
  private def setVariable(name: String, value: String) = s"""<block s="doSetVar"><l>$name</l>$value</block>"""
  private def letter(position: String) = s"""<block s="reportLetter">$position${variable("text")}</block>"""
  /** Whether the letter at `position` is visible, as Java's `trim` counts letters up to the space as whitespace. */
  private def visible(position: String) =
    s"""<block s="reportVariadicGreaterThan"><list><block s="reportUnicode">${letter(position)}</block><l>32</l></list></block>"""
  private def compare(selector: String, left: String, right: String) = s"""<block s="$selector"><list>$left$right</list></block>"""
  private def or(left: String, right: String) = s"""<block s="reportVariadicOr"><list>$left$right</list></block>"""

  private val trimBody =
    """<block s="doDeclareVariables"><list><l>first</l><l>last</l><l>result</l></list></block>""" +
      setVariable("first", "<l>1</l>") +
      setVariable("last", s"""<block s="reportTextAttribute"><l><option>length</option></l>${variable("text")}</block>""") +
      s"""<block s="doUntil">${or(compare("reportVariadicGreaterThan", variable("first"), variable("last")), visible(variable("first")))}""" +
      """<script><block s="doChangeVar"><l>first</l><l>1</l></block></script></block>""" +
      s"""<block s="doUntil">${or(compare("reportVariadicLessThan", variable("last"), variable("first")), visible(variable("last")))}""" +
      """<script><block s="doChangeVar"><l>last</l><l>-1</l></block></script></block>""" +
      setVariable("result", "<l></l>") +
      s"""<block s="doIf">${compare("reportVariadicLessThanOrEquals", variable("first"), variable("last"))}<script>""" +
      s"""<block s="doFor"><l>i</l>${variable("first")}${variable("last")}<script>""" +
      setVariable("result", s"""<block s="reportJoinWords"><list>${variable("result")}${letter(variable("i"))}</list></block>""") +
      "</script></block></script></block>" +
      report(variable("result"))

  /** The empty text is in every text; otherwise splitting at `part` gives more than one piece exactly where it occurs. */
  private val containsBody =
    s"""<block s="doIf">${compare("reportVariadicEquals", variable("part"), "<l></l>")}<script>${report("""<block s="reportTrue"></block>""")}</script></block>""" +
      report(compare("reportVariadicGreaterThan",
        s"""<block s="reportListAttribute"><l><option>length</option></l><block s="reportTextSplit">${variable("text")}${variable("part")}</block></block>""",
        "<l>1</l>"))

  private def builtin(name: String, arguments: List[BeExpression]): BeFunctionCall = {
    val definition = DefaultDefinitions.builtinFunctionsByName(name)
    BeFunctionCall.fromDefinition(definition, definition.inputs.zip(arguments).toMap)
  }

  val all: List[LibraryBlock] = List(
    LibraryBlock(BeIntrinsic.Pi, "pi", BlockType.Reporter, Nil, report("<l>3.141592653589793</l>"), _ => builtin("pi", Nil)),
    LibraryBlock(BeIntrinsic.TextTrim, "trim %'text'", BlockType.Reporter, List("%txt"), trimBody,
      arguments => TextFunctionality.call(BeIntrinsic.TextTrim, arguments.head, Nil)),
    LibraryBlock(BeIntrinsic.TextContains, "%'text' contains %'part'", BlockType.Predicate, List("%txt", "%txt"), containsBody,
      arguments => TextFunctionality.call(BeIntrinsic.TextContains, arguments.head, arguments.tail)))

  /** The block of a call of a built-in, with the call's inputs in the block's slot order (a text method's text first). */
  def of(call: BeFunctionCall): Option[(LibraryBlock, List[BeExpression])] =
    call.funcDef.intrinsic.flatMap(intrinsic => all.find(_.intrinsic == intrinsic)).map(_ -> (call.target.receiver.toList ++ call.arguments))

  def bySpec(spec: String): Option[LibraryBlock] =
    all.find(block => block.blockSpec == spec || SnapCustomBlockRules.slotNames(spec).size == block.slotNames.size &&
      SnapTurtleCatalog.pythonNameFromCustomSpec(spec) ==
        SnapTurtleCatalog.pythonNameFromCustomSpec(block.spec))

  /** Blocks a written project needs: those the program calls. */
  def requiredBy(expression: BeExpression): List[LibraryBlock] = all.filter(block => expression.subtree.exists {
    case call: BeFunctionCall => call.funcDef.intrinsic.contains(block.intrinsic)
    case _ => false
  })
}
