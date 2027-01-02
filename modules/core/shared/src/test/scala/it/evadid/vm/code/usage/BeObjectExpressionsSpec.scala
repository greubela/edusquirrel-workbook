package it.evadid.vm.code.usage

import it.evadid.vm.execution.StaticRuns.*

import it.evadid.core.datastructures.language.AppLanguage.*
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.controlStructures.BeSequence
import it.evadid.vm.code.defining.*
import it.evadid.vm.code.others.BeReturn
import it.evadid.vm.code.tree.BeExpressionReference
import it.evadid.vm.conversion.javacode.BeToJava
import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.vm.conversion.pythoncode.BeToPython
import it.evadid.vm.conversion.snapcode.BeToSnap
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.types.*
import munit.FunSuite
import upickle.default.*
import it.evadid.vm.code.errors.BeExpressionUnsupported
import it.evadid.vm.state.{ProgrammingStateBeExpression, ProgrammingStateTextBased}
import it.evadid.vm.execution.turtle.TurtleProgramAnalysis
import it.evadid.vm.execution.ExecutionOutcome

class BeObjectExpressionsSpec extends FunSuite {
  private def name(value: String) = BeEntityName.fromUniversalNameInParts(value)

  private def variable(value: String, dataType: BeDataType = BeDataType.Int) = BeDefineVariable(name(value), dataType)

  private def ref(value: BeDefineVariable) = BeUseValue(BeUseValueReference(value), None)

  private val reference = BeReference.OfClass(name("counter"))
  private val field = BeDefineAttribute(BeAttributeSignature(reference, name("value"), BeDataType.Int))
  private val argument = variable("initial")
  private val self = BeCurrentInstance(reference)
  private val constructor = BeFunctionSignature(BeFunctionKind.Constructor(reference), List(argument))
  private val getter = BeFunctionSignature(BeFunctionKind.Method(reference, name("get value")), Nil, Some(variable("result")))
  private val factory = BeFunctionSignature(BeFunctionKind.StaticMethod(reference, name("reset all")), Nil)
  private val owner = BeDefineClass(reference.name, None, List(field),
    Some(constructor.defined(BeSequence.optionalBody(List(BeAssignMember(self, field.signature, ref(argument)))))),
    List(getter.defined(BeSequence.optionalBody(List(BeReturn(Some(BeMemberAccess(self, field.signature)))))), factory.defined()))
  private val instance = variable("counter instance", BeDataType.ClassType(owner.name))
  private val literal = BeUseValue(BeDataValueLiteral("3"), None)
  private val construct = BeObjectCreation.of(reference, constructor, Seq(literal))
  private val invoke = BeFunctionCall.on(ref(instance), getter, Nil)
  private val program = BeSequence.optionalBody(List(owner, BeAssignVariable(instance, construct), invoke, BeFunctionCall(factory, Nil)))

  test("object syntax is emitted from the same language-neutral model") {
    val java = BeToJava.fragment(program, English)
    val python = ProgrammingStateTextBased.of(ProgrammingStateBeExpression.of(program), Python).toString
    assert(java.contains("Counter(int initial)"), java)
    assert(java.contains("this.value = initial;"), java)
    assert(java.contains("new Counter(3)"), java)
    assert(java.contains("counterInstance.getValue()"), java)
    assert(java.contains("Counter.resetAll()"), java)
    assert(python.contains("def __init__(self, initial: int)"), python)
    assert(python.contains("self.value = initial"), python)
    assert(python.contains("Counter(3)"), python)
    assert(python.contains("counter_instance.get_value()"), python)
    assert(python.contains("@staticmethod"), python)
    assert(python.contains("Counter.reset_all()"), python)
    assert(!python.contains("new Counter"), python)
    val returnedCall = BeToJava.fragment(BeReturn(Some(invoke)), English)
    assertEquals(returnedCall, "return counterInstance.getValue();")
  }

  test("object trees roundtrip through JSON and MessagePack") {
    val expression: BeExpression = program
    assertEquals(read[BeExpression](write(expression)), expression)
    assertEquals(readBinary[BeExpression](writeBinary(expression)), expression)
    assertEquals(construct.staticInformationExpression.staticType, BeDataType.ClassType(owner.name))
  }

  test("method receivers participate in traversal and replacement") {
    val children = invoke.structureInfo.getChildren(false, BeScope.GlobalScope())
    assert(children.exists { case BeExpressionReference(info, expr) => info.myRoleInParent == BeChildRole.Receiver && expr == ref(instance); case _ => false })
    val replacement = invoke.structureInfo.withReplacedChildren(Map(BeChildRole.Receiver -> self)).asInstanceOf[BeFunctionCall]
    assertEquals(replacement.receiver, Some(self))
    assertEquals(replacement.signature, getter)
    val assignment = BeAssignMember(self, field.signature, literal)
    val changed = assignment.structureInfo.withReplacedChildren(Map(BeChildRole.ValueInAssignment -> ref(argument))).asInstanceOf[BeAssignMember]
    assertEquals(changed.value, ref(argument))
    assertEquals(changed.receiver, self)
  }

  test("object types are checked without pretending to be literals or numeric values") {
    val kind = BeDataType.ClassType(owner.name)
    assertEquals(kind.canTakeValuesFrom(kind), AssigningPossibleWithSameType(kind))
    assertEquals(kind.canTakeValuesFrom(BeDataType.Int), AssigningNotPossible())
    assertEquals(BeDataType.Int.canTakeValuesFrom(kind), AssigningNotPossible())
    assert(!kind.isValidLiteral("Counter()"))
    val alternatives = BeDataType.BeUnionAllowedTypes(Set(kind, BeDataType.Int))
    assertEquals(BeDataType.typeIntersection(kind, alternatives), Some(kind))
    assertEquals(kind.canTakeValuesFrom(alternatives), AssigningPossibleWithImplicitCast(kind))
  }

  test("Snap rejects object functionality instead of dropping it") {
    intercept[Exception](BeToSnap.document(ProgrammingStateBeExpression.of(program)))
    intercept[Exception](BeToSnap.document(ProgrammingStateBeExpression.of(invoke)))
  }
  test("preserved source has explicit provenance and cannot leak into another language") {
    val unsupported: BeExpression = BeExpressionUnsupported("with resource:\n    pass", Some(Python))
    assertEquals(read[BeExpression](write(unsupported)), unsupported)
    assert(BeToPython.fragment(unsupported, English).contains("with resource:"))
    intercept[IllegalArgumentException](BeToJava.fragment(unsupported, English))
  }

  test("an object is of the class made, whichever class's constructor sets it up") {
    val special = BeReference.OfClass(name("special counter"))
    val made = BeObjectCreation.of(special, constructor, Seq(literal))
    assertEquals(made.staticInformationExpression.staticType, BeDataType.ClassType(special.name))
    assertEquals(made.constructorCall.signature, constructor)
    assertEquals(BeToJava.fragment(made, English), "new SpecialCounter(3)")
  }

  test("a method is called on an object, a constructor on a new one or the superclass's part") {
    intercept[IllegalArgumentException](BeFunctionCall(getter, Nil))
    intercept[IllegalArgumentException](BeFunctionCall.on(self, factory, Nil))
    intercept[IllegalArgumentException](BeFunctionCall(constructor, Seq(literal)))
    intercept[IllegalArgumentException](BeFunctionCall.on(self, constructor, Seq(literal)))
    intercept[IllegalArgumentException](BeFunctionCall.on(BeNewInstance(reference), getter, Nil))
    intercept[IllegalArgumentException](BeObjectCreation(BeFunctionCall.on(BeSuperInstance(reference), constructor, Seq(literal))))
  }

  test("calls and attribute accesses refer to the one definition in the tree") {
    assertEquals(invoke.signature.reference, owner.methods.head.signature.reference)
    assertEquals(construct.constructorCall.signature.reference, owner.constructor.get.signature.reference)
    assertNotEquals(getter.reference, factory.reference)
    assertEquals(program.subtree.count(_.isInstanceOf[BeNamedFunction]), 3)
  }

  test("the drawing simulator reports unsupported object execution") {
    val execution = staticTurtleRun(program)
    assert(execution.executionStatus.isInstanceOf[ExecutionOutcome.Failed], execution)
  }

}
