package it.evadid.vm.state.snap

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.{BeFor, BeForEach, BeIfElse, BeRepeatNr, BeTry, BeWhile}
import it.evadid.vm.code.defining.{BeDefineVariable, BeIntrinsic}
import it.evadid.vm.code.others.BeThrow
import it.evadid.vm.code.usage.{BeAssignVariable, BeFunctionCall, BeUseValue}
import it.evadid.vm.execution.turtle.TurtleOperations
import it.evadid.vm.types.BeUseValueReference
import it.evadid.vm.state.snap.SnapVocabulary.BlockCategory

/** Snap's palette: the categories it shows blocks in, in its order (their colours are in `colors.css`, see
  * [[it.evadid.vm.blocks.BlockPalette]]). The one place for this, used by the
  * native Snap editor's grouped palette (with the category Snap stores for each selector) and by the block editor's
  * Snap look (with [[categoryOf]], as it draws without loading Snap).
  */
object SnapPalette {

  /** The category whose palette shows blocks of `category`: Snap shows list and other blocks under Variables
    * (objects.js: `if (cat === 'lists') {cat = 'variables'; }`).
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

  /** The category of the Snap block a program node converts to; a program's own functions are custom blocks, which
    * Snap files under Other.
    */
  def categoryOf(expression: BeExpression): BlockCategory = expression match {
    case _: BeForEach => BlockCategory.Lists
    case _: BeIfElse | _: BeWhile | _: BeRepeatNr | _: BeFor | _: BeTry | _: BeThrow => BlockCategory.Control
    case _: BeAssignVariable | _: BeDefineVariable | BeUseValue(_: BeUseValueReference, _) => BlockCategory.Variables
    case call: BeFunctionCall => call.signature.intrinsic.fold(BlockCategory.Other)(intrinsicCategory(call, _))
    case _ => BlockCategory.Other
  }

  /** The category a palette offers a statement in: that of the value a printing statement shows (`print(len(items))`
    * offers Snap's `length of`), otherwise its own.
    */
  def offeredIn(statement: BeExpression): BlockCategory = statement match {
    case call: BeFunctionCall if call.signature.intrinsic.contains(BeIntrinsic.Print) => call.arguments match {
      case Seq(shown@(_: BeFunctionCall | BeUseValue(_: BeUseValueReference, _))) => categoryOf(shown)
      case _ => categoryOf(call)
    }
    case other => categoryOf(other)
  }

  private def intrinsicCategory(call: BeFunctionCall, intrinsic: BeIntrinsic): BlockCategory = {
    import BeIntrinsic.*
    intrinsic match {
      case Turtle =>
        val name = call.signature.name
        SnapBlockCatalog.Primitives.find(_.operation.exists(operation => TurtleOperations.name(operation) == name))
          .fold(BlockCategory.Pen)(_.tab.category)
      case Print | PrintErr | PrintInline | PrintInlineErr => BlockCategory.Looks
      case FetchText => BlockCategory.Sensing
      case ListIndexOf | ListRemoveAt | ListInsert | ListOf | ListFilled | ListTable | ListGet | ListSet | ListAppend | ListLength |
           ListContains | ListFrom | TextCharacters => BlockCategory.Lists
      case SetOf | SetAdd | SetRemove | SetContains | SetSize | SetFrom | SetUnion | SetIntersection | SetDifference |
           SetAddAll | SetRetainAll | SetRemoveAll | SetContainsAll => BlockCategory.Lists
      case DictOf | DictGet | DictGetOrDefault | DictPut | DictContainsKey | DictRemove | DictSize | DictKeys | DictValues |
           DictFrom => BlockCategory.Lists
      case _ => BlockCategory.Operators
    }
  }
}
