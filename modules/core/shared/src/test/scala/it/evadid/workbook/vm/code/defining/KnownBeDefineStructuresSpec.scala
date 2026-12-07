package it.evadid.workbook.vm.code.defining

import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, KnownBeDefineStructures}
import it.evadid.vm.types.BeDataType
import munit.FunSuite

class KnownBeDefineStructuresSpec extends FunSuite {
  private def functionsNamed(name: String): List[BeDefineFunction] =
    KnownBeDefineStructures.byName(name).collect { case fn: BeDefineFunction => fn }

  private lazy val turtleClass: BeDefineClass =
    KnownBeDefineStructures.byName("turtle").collectFirst { case cls: BeDefineClass => cls }.get

  test("known definition cache returns all function overloads associated with an entity name") {
    val plusDefinitions = functionsNamed("+")
    assert(plusDefinitions.size >= 5)
    assert(plusDefinitions.forall(_.functionTypeInfo.displayName.universalInterpretation() == "+"))
  }

  test("operator definitions are actual BeDefineFunctions with multiple typed alternatives") {
    val comparisonDefinitions = functionsNamed(">")
    assert(comparisonDefinitions.size >= 2)
    assert(comparisonDefinitions.forall(_.inputs.size == 2))
  }

  test("all cached classes are named and retrievable") {
    KnownBeDefineStructures.classes.foreach { clazz =>
      val universalName = clazz.name.universalInterpretation()

      assert(universalName.nonEmpty)
      assert(KnownBeDefineStructures.byName(universalName).contains(clazz))
      assert(clazz.staticInformationExpression.syntaxErrors.isEmpty)
    }
  }

  test("turtle class is a sensible class definition with fully formed methods") {
    val expectedMethodNames = Set(
      "forward", "backward", "left", "right", "pen_up", "pen_down", "circle", "goto", "setheading", "speed", "color", "pensize",
      "home"
    )
    val actualMethodNames = turtleClass.methods.map(_.functionTypeInfo.displayName.universalInterpretation()).toSet

    assert(expectedMethodNames.subsetOf(actualMethodNames))
    assert(turtleClass.methods.nonEmpty)
    assert(turtleClass.attributes.isEmpty)
    assert(turtleClass.staticInformationExpression.syntaxErrors.isEmpty)

    turtleClass.methods.foreach { method =>
      assertEquals(method.functionTypeInfo.isMethodInClass.map(_.name.universalInterpretation()), Some(turtleClass.name.universalInterpretation()))
      assert(method.functionTypeInfo.isNamed.nonEmpty)
      assert(method.functionTypeInfo.displayName.universalInterpretation().nonEmpty)
      assert(method.outputs.nonEmpty)
      assertEquals(method.outputs.map(_.variableType), Some(BeDataType.Unit))
      assert(KnownBeDefineStructures.methods.contains(method))
      assert(!KnownBeDefineStructures.functions.contains(method))
      assert(KnownBeDefineStructures.byName(method.functionTypeInfo.displayName.universalInterpretation()).contains(method))
    }
  }

  test("turtle method parameter definitions preserve expected names and types") {
    val methodsByName = turtleClass.methods
      .map(method => method.functionTypeInfo.displayName.universalInterpretation() -> method)
      .toMap

    assertEquals(methodsByName("forward").inputs.map(_.name.universalInterpretation()), List("distance"))
    assertEquals(methodsByName("forward").inputs.map(_.variableType), List(BeDataType.Numeric))
    assertEquals(methodsByName("goto").inputs.map(_.name.universalInterpretation()), List("x", "y"))
    assertEquals(methodsByName("goto").inputs.map(_.variableType), List(BeDataType.Numeric, BeDataType.Numeric))
    assertEquals(methodsByName("color").inputs.map(_.name.universalInterpretation()), List("value"))
    assertEquals(methodsByName("color").inputs.map(_.variableType), List(BeDataType.String))
    assert(methodsByName("pen_up").inputs.isEmpty)
    assert(methodsByName("pen_down").inputs.isEmpty)
  }

  test("standalone builtin functions are fully named and separate from turtle methods") {
    val builtinNames = KnownBeDefineStructures.functions.map(_.functionTypeInfo.displayName.universalInterpretation()).toSet

    assert(builtinNames.contains("str"))
    assert(builtinNames.contains("print"))
    assert(!builtinNames.contains("forward"))
    KnownBeDefineStructures.functions.foreach { function =>
      assert(function.functionTypeInfo.isMethodInClass.isEmpty)
      assert(function.functionTypeInfo.isNamed.nonEmpty)
      assert(function.functionTypeInfo.displayName.universalInterpretation().nonEmpty)
      assert(function.outputs.nonEmpty)
      assert(KnownBeDefineStructures.byName(function.functionTypeInfo.displayName.universalInterpretation()).contains(function))
    }
  }

  test("operator overloads keep names, parameters, outputs, and lookup coverage") {
    KnownBeDefineStructures.operators.foreach { operator =>
      val name = operator.functionTypeInfo.displayName.universalInterpretation()

      assert(name.nonEmpty)
      assert(operator.functionTypeInfo.isNamed.nonEmpty)
      assert(operator.inputs.nonEmpty)
      assert(operator.outputs.nonEmpty)
      assert(operator.inputs.forall(input => input.name.universalInterpretation().nonEmpty))
      assert(KnownBeDefineStructures.byName(name).contains(operator))
    }

    assert(functionsNamed("+").exists(_.inputs.map(_.variableType) == List(BeDataType.String, BeDataType.String)))
    assert(functionsNamed("+").exists(_.inputs.map(_.variableType) == List(BeDataType.Numeric, BeDataType.Numeric)))
    assert(functionsNamed("not in").exists(_.outputs.exists(_.variableType == BeDataType.Boolean)))
  }

  test("operator aliases resolve to the same cached definitions") {
    assertEquals(KnownBeDefineStructures.byName("&&"), KnownBeDefineStructures.byName("and"))
    assertEquals(KnownBeDefineStructures.byName("||"), KnownBeDefineStructures.byName("or"))
    assertEquals(KnownBeDefineStructures.byName("!"), KnownBeDefineStructures.byName("not"))
  }

  test("the offered Turtle dependency contains only real Python turtle commands") {
    val pythonApi = Set("forward", "backward", "left", "right", "penup", "pendown", "circle", "goto",
      "setheading", "speed", "color", "pensize", "home", "setx", "sety", "dot", "showturtle", "hideturtle", "reset", "clear", "write")
    val names = turtleClass.methods.map(_.functionTypeInfo.displayName.universalInterpretation()).map {
      case "pen_up" => "penup"
      case "pen_down" => "pendown"
      case other => other
    }.toSet
    assertEquals(names, pythonApi)
    // Queries such as towards() must not masquerade as commands that rotate the turtle.
    assert(!names.contains("towards"))
  }
}
