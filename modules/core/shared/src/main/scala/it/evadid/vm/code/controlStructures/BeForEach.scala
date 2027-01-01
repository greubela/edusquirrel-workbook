package it.evadid.vm.code.controlStructures

import it.evadid.vm.code.abstractions.{BeControlStructure, BeExpression}
import it.evadid.vm.code.defining.BeDefineVariable
import it.evadid.vm.code.tree.{BeExpressionNode, BeExpressionReference}
import it.evadid.vm.io.BeExpressionStructureInfo
import it.evadid.vm.types.*
import it.evadid.vm.types.BeScope.InSequenceScope
import upickle.ReadWriter

import upickle.default.*

/** A loop over the items of a list or set, the keys of a dictionary, or the characters of a text, in their order:
  * `variable` holds each in turn (Python `for x in xs:`, Java `for (T x : xs)`, Snap `for each item in list`). Changing
  * the collection's size while the loop runs stops the run, as Java and Python (for sets and dictionaries) do. A text's
  * characters are its code points, as Python's; Java loops over `WorkbookHelper.characters(text)`, Snap has no such loop.
  */
case class BeForEach(variable: BeDefineVariable, collection: BeExpression, body: BeSequence) extends BeControlStructure derives ReadWriter {

  override def allPossibleBodies: Seq[BeExpression] = List(body)


  override lazy val structureInfo: BeExpressionStructureInfo[?] = new BeExpressionStructureInfo(this) {

    override def getChildrenAndExtension(myScope: BeScope): List[BeExpressionNode] =
      List(
        BeExpressionReference(BeChildInfo(BeChildRole.ExpressionInSequence(0), myScope), collection),
        BeExpressionReference(BeChildInfo(BeChildRole.BodySequence(0), InSequenceScope(body, myScope)), body)
      )

    override def withReplacedChildren(newChildren: Map[BeChildRole, BeExpression]): BeForEach = {
      val newCollection = newChildren.getOrElse(BeChildRole.ExpressionInSequence(0), collection)
      val newBody = newChildren.collectFirst {
        case (BeChildRole.BodySequence(0), seq: BeSequence) => seq
      }.getOrElse(body)
      copy(collection = newCollection, body = newBody)
    }
  }
}

object BeForEach {
  /** Whether `loop` iterates a text's characters ([[itemType]]). */
  def iteratesText(loop: BeForEach): Boolean = loop.collection.staticInformationExpression.staticType == BeDataType.String

  /** The type of the values a loop over a value of `collection` type gives: a list's or set's items, a dictionary's keys,
    * a text's characters (texts); `None` for values not known to be collections or texts.
    */
  def itemType(collection: BeDataType): Option[BeDataType] = collection match {
    case BeDataType.ListType(element) => Some(element)
    case BeDataType.SetType(element) => Some(element)
    case BeDataType.DictType(key, _) => Some(key)
    case BeDataType.String => Some(BeDataType.String)
    case _ => None
  }
}
