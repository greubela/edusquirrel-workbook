package it.evadid.vm.conversion.expressionsnap

import it.evadid.vm.conversion.snapxml.SnapXmlText
import it.evadid.vm.conversion.snapexpression.SnapTypeHeaders

import it.evadid.vm.conversion.snapexpression.SnapControlFlow
import it.evadid.vm.conversion.snapexpression.SnapCustomBlockRules
import it.evadid.vm.conversion.snapexpression.SnapExpressionSupport
import it.evadid.vm.conversion.snapexpression.SnapInputCodec
import it.evadid.vm.conversion.snapmodelxml.SnapModelToXml.toXml

import it.evadid.vm.BeProgram
import it.evadid.vm.code.defining.BeDefineFunction
import it.evadid.workbook.interactions.programming.*
import it.evadid.workbook.interactions.programming.state.*
import it.evadid.workbook.interactions.programming.state.snap.*
import it.evadid.workbook.interactions.programming.state.snap.SnapVocabulary.{BlockCategory, BlockType}
import it.evadid.workbook.interactions.programming.programmingExerciseRegular.*
import it.evadid.workbook.interactions.programming.programmingExerciseTurtle.*

/** The `<block-definition>` of each function a Snap project is written with ([[SnapProjectXml]]): its label from the
  * function's name words, its slots, block type and palette category.
  */
object SnapCustomBlockMerge {

  /** Palette category for blocks Python declares from scratch: the exercise palette's own Variables tab. */
  val DefaultNewBlockCategory: BlockCategory = BlockCategory.fromXml(SnapTurtleCatalog.PaletteTab.Variables.toString)

  /** Everything needed to emit one `<block-definition>` and its calls. */
  final case class CustomBlockPlan(
      pythonName: String,
      spec: String,
      slotNames: List[String],
      slotTypes: List[String],
      blockType: BlockType,
      category: BlockCategory,
      extraAttributes: String,
      commentXml: String,
      variablesXml: String,
      headerXml: String,
      codeXml: String,
      translationsXml: String,
      inputsXml: String,
      scriptsXml: String,
      /** Python parameter name → slot name of this definition. */
      parameterSlots: Map[String, String]
  ) {

    /** The `s` every `<custom-block>` calling this definition must carry. */
    def callSpec: String = SnapCustomBlockRules.blockSpec(spec, slotTypeOf)

    def slotTypeOf(slotName: String): String =
      slotNames.indexOf(slotName) match
        case -1 => SnapCustomBlockRules.DefaultSlotType
        case index => slotTypes.lift(index).getOrElse(SnapCustomBlockRules.DefaultSlotType)

    /** Child order follows Snap's own `CustomBlockDefinition.toXML`. */
    def toXml(bodyXml: String): String = {
      val script = if bodyXml.nonEmpty then s"<script>$bodyXml</script>" else ""
      val attributes =
        s"""s="${SnapXmlText.escape(spec)}" type="${blockType.xml}" category="${SnapXmlText.escape(category.xml)}"$extraAttributes"""
      s"<block-definition $attributes>" +
        commentXml + variablesXml + headerXml + codeXml + translationsXml + inputsXml + script + scriptsXml +
        "</block-definition>"
    }
  }

  /** The planned definitions of one project, in emission order. */
  final class CustomBlockPlans(val ordered: List[CustomBlockPlan]) {
    private val byPythonName: Map[String, CustomBlockPlan] =
      ordered.map(plan => plan.pythonName -> plan).toMap

    def get(pythonName: String): Option[CustomBlockPlan] = byPythonName.get(pythonName)

    def categories: List[BlockCategory] = ordered.map(_.category).distinct
  }

  object CustomBlockPlans {
    val empty: CustomBlockPlans = new CustomBlockPlans(Nil)
  }

  /** One fresh definition per function; Python decides whether the block reports a value. */
  def planFor(defs: List[BeDefineFunction], newBlockCategory: BlockCategory = DefaultNewBlockCategory): CustomBlockPlans =
    new CustomBlockPlans(defs.map { defn =>
      freshPlan(SnapExpressionSupport.pythonNameOf(defn), defn.inputs.map(SnapControlFlow.variableName), newBlockCategory)
        // The code-mapping header keeps the types Snap's slots cannot show.
        .copy(blockType = blockTypeOf(defn), headerXml = s"<header>${SnapXmlText.escape(SnapTypeHeaders.functionHeader(defn))}</header>")
    })

  /** Snap's block type for a definition: one returning a truth value is a predicate, any other value a reporter. */
  def blockTypeOf(defn: BeDefineFunction): BlockType = defn.outputs match {
    case None => BlockType.Command
    case Some(output) if output.variableType == it.evadid.vm.types.BeDataType.Boolean => BlockType.Predicate
    case Some(_) => BlockType.Reporter
  }

  /** A function's definition: its name words as the label, numeric slots. */
  private def freshPlan(pythonName: String, parameters: List[String], category: BlockCategory): CustomBlockPlan = {
    val slotNames = SnapTurtleCatalog.uniqueSlotNames(parameters)
    val slotTypes = List.fill(slotNames.size)("%n")
    CustomBlockPlan(
      pythonName = pythonName,
      spec = SnapTurtleCatalog.customBlockSemanticSpec(pythonName, parameters),
      slotNames = slotNames.toList,
      slotTypes = slotTypes,
      blockType = BlockType.Command,
      category = category,
      extraAttributes = "",
      commentXml = "",
      variablesXml = "",
      headerXml = "<header></header>",
      codeXml = "<code></code>",
      translationsXml = "<translations></translations>",
      inputsXml = inputsXmlFor(slotTypes),
      scriptsXml = "",
      parameterSlots = parameters.zip(slotNames).toMap
    )
  }

  private def inputsXmlFor(slotTypes: List[String]): String =
    slotTypes
      .map(slotType => s"""<input type="${SnapXmlText.escape(slotType)}"></input>""")
      .mkString("<inputs>", "", "</inputs>")
}
