package it.evadid.vm.code.defining

import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.{BeChildRole, BeScope}
import munit.FunSuite

class BeUnknownDependencySpec extends FunSuite {
  private def clazz(name: String) = BeDefineClass(BeEntityName.fromCodeString(name), Nil, Nil)

  private def function(name: String) = BeDefineFunction(Nil, None, BeExpression.pass,
    BeDefineFunction.functionInfo(BeEntityName.fromCodeString(name)))

  private val original = BeUnknownDependency(List(clazz("Root")), List(clazz("Member")), List(function("helper")))

  test("dependency children can be replaced by index without mixing classes and functions") {
    val replacements = Map[BeChildRole, BeExpression](
      BeChildRole.ExpressionInSequence(0) -> clazz("OtherRoot"),
      BeChildRole.ExpressionInSequence(1) -> clazz("OtherMember"),
      BeChildRole.ExpressionInSequence(2) -> function("otherHelper"))
    val updated = original.structureInfo.withReplacedChildren(replacements).asInstanceOf[BeUnknownDependency]
    assertEquals(updated.rootClasses, List(clazz("OtherRoot")))
    assertEquals(updated.memberClasses, List(clazz("OtherMember")))
    assertEquals(updated.definedFunctions, List(function("otherHelper")))
    assertEquals(updated.definedClasses, updated.rootClasses ++ updated.memberClasses)
    val children = updated.structureInfo.getChildren(withExtensions = false, BeScope.GlobalScope())
    assertEquals(children.size, 3)
  }

  test("missing or wrongly typed replacements retain the original definitions") {
    assertEquals[BeExpression, BeExpression](original.structureInfo.withReplacedChildren(Map.empty), original)
    val wrong = Map[BeChildRole, BeExpression](
      BeChildRole.ExpressionInSequence(0) -> function("wrong"),
      BeChildRole.ExpressionInSequence(1) -> BeExpression.pass,
      BeChildRole.ExpressionInSequence(2) -> clazz("Wrong"))
    assertEquals[BeExpression, BeExpression](original.structureInfo.withReplacedChildren(wrong), original)
  }

  test("unknown dependency definitions survive current-schema serialization") {
    import upickle.default.{read, write}
    Seq(original, BeUnknownDependency(Nil, Nil, Nil)).foreach { dependency =>
      assertEquals(read[BeUnknownDependency](write(dependency)), dependency)
      assertEquals(read[BeExpression](write[BeExpression](dependency)), dependency: BeExpression)
    }
  }
}
