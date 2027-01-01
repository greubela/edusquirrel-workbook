package it.evadid.vm.code.controlStructures

import it.evadid.vm.code.abstractions.{BeControlStructure, BeExpression}
import it.evadid.vm.code.defining.{BeDefineVariable, BeReference}
import it.evadid.vm.code.tree.{BeExpressionNode, BeExpressionReference}
import it.evadid.vm.io.BeExpressionStructureInfo
import it.evadid.vm.types.{BeChildInfo, BeChildRole, BeScope}
import it.evadid.vm.types.BeScope.InSequenceScope
import upickle.default.{ReadWriter, macroRW}

/** What runs when an error of the class `caught`, or of one deriving from it, is thrown; `variable` holds the error in
  * the `body` and only there, if the program names it.
  */
case class BeErrorHandler(caught: BeReference.OfClass, variable: Option[BeDefineVariable], body: BeSequence)

object BeErrorHandler {

  import BeExpression.given

  given ReadWriter[BeErrorHandler] = macroRW
}

/** Runs `body`; an error thrown there ends it and runs the first of the `handlers` that catches it, if one does. No
  * handler stands after one that catches all it would ([[it.evadid.vm.naming.ErrorKind.covered]]).
  */
case class BeTry(body: BeSequence, handlers: List[BeErrorHandler]) extends BeControlStructure {

  override def allPossibleBodies: Seq[BeExpression] = bodies

  private def bodies: List[BeSequence] = body +: handlers.map(_.body)

  override lazy val structureInfo: BeExpressionStructureInfo[?] = new BeExpressionStructureInfo[BeTry](this) {
    override def withReplacedChildren(newChildren: Map[BeChildRole, BeExpression]): BeTry = {
      def replaced(index: Int, current: BeSequence) =
        newChildren.get(BeChildRole.BodySequence(index)).collect { case sequence: BeSequence => sequence }.getOrElse(current)

      BeTry(replaced(0, body), handlers.zipWithIndex.map((handler, index) => handler.copy(body = replaced(index + 1, handler.body))))
    }

    override def getChildrenAndExtension(myScope: BeScope): Seq[BeExpressionNode] = bodies.zipWithIndex.map((sequence, index) =>
      BeExpressionReference(BeChildInfo(BeChildRole.BodySequence(index), InSequenceScope(sequence, myScope)), sequence))
  }
}
