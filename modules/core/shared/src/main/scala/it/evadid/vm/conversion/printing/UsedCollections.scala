package it.evadid.vm.conversion.printing

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineAttribute, BeDefineVariable, BeFunctionSignature, BeIntrinsic}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.modules.{DictFunctionality, ListFunctionality, SetFunctionality}
import it.evadid.vm.types.BeDataType

/** The kinds of collections a program uses, for a language that imports them (Java, Scala). A dictionary's keys and values
  * are written as new lists.
  */
private[conversion] final case class UsedCollections(lists: Boolean, sets: Boolean, dicts: Boolean)

private[conversion] object UsedCollections {
  def of(program: BeExpression): UsedCollections = {
    def uses(operation: BeFunctionSignature => Boolean, dataType: BeDataType => Boolean) = program.subtree.exists {
      case call: BeFunctionCall => operation(call.signature)
      case variable: BeDefineVariable => dataType(variable.variableType)
      case attribute: BeDefineAttribute => dataType(attribute.signature.attributeType)
      case _ => false
    }

    UsedCollections(
      uses(definition => ListFunctionality.isListOperation(definition) || definition.intrinsic.exists(Set(BeIntrinsic.DictKeys, BeIntrinsic.DictValues)),
        _.isInstanceOf[BeDataType.ListType]),
      uses(SetFunctionality.isSetOperation, _.isInstanceOf[BeDataType.SetType]),
      uses(DictFunctionality.isDictOperation, _.isInstanceOf[BeDataType.DictType]))
  }
}
