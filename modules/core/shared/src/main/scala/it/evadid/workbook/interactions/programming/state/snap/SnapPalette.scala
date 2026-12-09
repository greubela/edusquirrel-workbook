package it.evadid.workbook.interactions.programming.state.snap

import it.evadid.core.datastructures.color.RGBColor
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeRepeatNr, BeWhile}
import it.evadid.vm.code.defining.{BeDefineVariable, BeIntrinsic}
import it.evadid.vm.code.usage.{BeAssignVariable, BeFunctionCall, BeUseValue}
import it.evadid.vm.conversion.intrinsics.TurtleIntrinsics
import it.evadid.vm.types.BeUseValueReference
import it.evadid.workbook.interactions.programming.state.snap.SnapVocabulary.BlockCategory

/** Snap's palette: the categories it shows blocks in, in its order and colours. The one place for this, used by the
  * native Snap editor's grouped palette (with the category Snap stores for each selector) and by the block editor's
  * Snap look (with [[categoryOf]], as it draws without loading Snap).
  */
object SnapPalette {

  /** The category whose palette shows blocks of `category`: Snap shows list and other blocks under Variables
    * (adjustedObjects.js: `if (cat === 'lists') {cat = 'variables'; }`).
    */
  def shownIn(category: BlockCategory): BlockCategory = category match {
    case BlockCategory.Lists | BlockCategory.Other => BlockCategory.Variables
    case other => other
  }

  /** `items` by the category whose palette shows them, Snap's categories in its order and others after them; items
    * without a category go to Variables, which `withVariables` keeps even without items (it holds the buttons that
    * create variables and blocks).
    */
  def grouped[A](items: Seq[A], categoryOf: A => Option[BlockCategory], withVariables: Boolean = false): Seq[(BlockCategory, Seq[A])] = {
    val shown = items.map(item => item -> shownIn(categoryOf(item).getOrElse(BlockCategory.Variables)))
    val present = shown.map(_._2).distinct ++ Option.when(withVariables)(BlockCategory.Variables)
    val ordered = BlockCategory.builtIn.filter(present.contains) ++ present.filterNot(_.isBuiltIn).distinct
    ordered.map(category => category -> shown.collect { case (item, `category`) => item })
  }

  /** Snap's colour of a category: `SpriteMorph.prototype.blockColor` of the bundled editor (adjustedObjects.js). The
    * native editor reads Snap's own table; this copy is for drawing without Snap. A custom category's colour is saved in
    * its project, so without the project it is Other's.
    */
  def color(category: BlockCategory): RGBColor = category match {
    case BlockCategory.Motion => RGBColor(74, 108, 212)
    case BlockCategory.Looks => RGBColor(143, 86, 227)
    case BlockCategory.Sound => RGBColor(207, 74, 217)
    case BlockCategory.Pen => RGBColor(0, 161, 120)
    case BlockCategory.Control => RGBColor(230, 168, 34)
    case BlockCategory.Sensing => RGBColor(4, 148, 220)
    case BlockCategory.Operators => RGBColor(98, 194, 19)
    case BlockCategory.Variables => RGBColor(243, 118, 29)
    case BlockCategory.Lists => RGBColor(217, 77, 17)
    case BlockCategory.Embroidery => RGBColor(0, 120, 0)
    case BlockCategory.Other | BlockCategory.Custom(_) => RGBColor(150, 150, 150)
  }

  /** The category of the Snap block a program node converts to; a program's own functions are custom blocks, which
    * Snap files under Other.
    */
  def categoryOf(expression: BeExpression): BlockCategory = expression match {
    case _: BeForEach => BlockCategory.Lists
    case _: BeIfElse | _: BeWhile | _: BeRepeatNr | _: BeFor => BlockCategory.Control
    case _: BeAssignVariable | _: BeDefineVariable | BeUseValue(_: BeUseValueReference, _) => BlockCategory.Variables
    case call: BeFunctionCall => call.funcDef.intrinsic.fold(BlockCategory.Other)(intrinsicCategory(call, _))
    case _ => BlockCategory.Other
  }

  /** The category a palette offers a statement in: that of the value a printing statement shows (`print(len(items))`
    * offers Snap's `length of`), otherwise its own.
    */
  def offeredIn(statement: BeExpression): BlockCategory = statement match {
    case call: BeFunctionCall if call.funcDef.intrinsic.contains(BeIntrinsic.Print) => call.arguments match {
      case Seq(shown @ (_: BeFunctionCall | BeUseValue(_: BeUseValueReference, _))) => categoryOf(shown)
      case _ => categoryOf(call)
    }
    case other => categoryOf(other)
  }

  private def intrinsicCategory(call: BeFunctionCall, intrinsic: BeIntrinsic): BlockCategory = {
    import BeIntrinsic.*
    intrinsic match {
      case Turtle =>
        val name = call.funcDef.functionTypeInfo.displayName
        SnapTurtleCatalog.Primitives.find(primitive => TurtleIntrinsics.named(primitive.turtleCommand).exists(_.name == name))
          .fold(BlockCategory.Pen)(_.tab.category)
      case Print | PrintErr | PrintInline | PrintInlineErr => BlockCategory.Looks
      case FetchText => BlockCategory.Sensing
      case ListIndexOf | ListRemoveAt | ListInsert | ListOf | ListFilled | ListGet | ListSet | ListAppend | ListLength |
           ListContains | ListFrom => BlockCategory.Lists
      case SetOf | SetAdd | SetRemove | SetContains | SetSize | SetFrom | SetUnion | SetIntersection | SetDifference |
           SetAddAll | SetRetainAll | SetRemoveAll | SetContainsAll => BlockCategory.Lists
      case DictOf | DictGet | DictGetOrDefault | DictPut | DictContainsKey | DictRemove | DictSize | DictKeys | DictValues |
           DictFrom => BlockCategory.Lists
      case _ => BlockCategory.Operators
    }
  }
}
