package it.evadid.vm.types

import it.evadid.vm.code.defining.BeDefineVariable


sealed trait BeChildRole {

  def withIncrementedNrOrThis: BeChildRole = this

}

object BeChildRole {

  case object NoRole extends BeChildRole

  /* SEQUENCE ROLES */
  sealed trait BeChildSequenceRole extends BeChildRole

  case class BodySequence(nr: Int) extends BeChildSequenceRole {
    override def withIncrementedNrOrThis: BeChildRole = BodySequence(nr + 1)
  }

  /* EXPRESSION ROLES */
  sealed trait BeChildExpressionRole extends BeChildRole

  case class ExpressionInSequence(nr: Int) extends BeChildExpressionRole {
    override def withIncrementedNrOrThis: BeChildRole = ExpressionInSequence(nr + 1)

  }

  case object ConditionInControlStructure extends BeChildExpressionRole

  case class AttributeInClass(nr: Int) extends BeChildExpressionRole {
    override def withIncrementedNrOrThis: BeChildRole = AttributeInClass(nr + 1)
  }

  case object ConstructorInClass extends BeChildExpressionRole

  case class MethodInClass(nr: Int) extends BeChildExpressionRole {
    override def withIncrementedNrOrThis: BeChildRole = MethodInClass(nr + 1)
  }

  /** A static attribute of a class: one variable for the class, not one per instance. */
  case class StaticAttributeInClass(nr: Int) extends BeChildExpressionRole {
    override def withIncrementedNrOrThis: BeChildRole = StaticAttributeInClass(nr + 1)
  }

  /* DATA ROLES */
  sealed trait BeChildDataRole extends BeChildRole {

  }

  case class FunctionParameter(nr: Int) extends BeChildDataRole {
    override def withIncrementedNrOrThis: BeChildRole = FunctionParameter(nr + 1)
  }

  case class ReturnValue(nr: Int) extends BeChildDataRole {
    override def withIncrementedNrOrThis: BeChildRole = ReturnValue(nr + 1)
  }

  case class ValueForVariable(associatedVariable: BeDefineVariable) extends BeChildDataRole

  case object Receiver extends BeChildDataRole

  /** The constructor's call that sets up the object made around it. */
  case object ConstructorCall extends BeChildDataRole

  case object ValueInAssignment extends BeChildDataRole

  /* EDITOR ROLES */
  sealed trait BeChildEditorRole extends BeChildRole

  case class RecentlyInsertedInto(intoRole: BeChildRole) extends BeChildEditorRole

}
