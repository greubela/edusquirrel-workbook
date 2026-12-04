package it.evadid.vm.conversion.binding

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.ReadText

import it.evadid.vm.conversion.dependencies.KnownDependencies

import it.evadid.vm.modules.TurtleFunctionality
import it.evadid.workbook.interactions.programming.state.ProgrammingState


import it.evadid.vm.conversion.binding.SymbolTable
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.conversion.intrinsics.{IntrinsicSpellings, SystemIntrinsics, TurtleIntrinsics}
import it.evadid.core.datastructures.language.AppLanguage.{English, German}
import it.evadid.core.datastructures.vectorShapes.svg.{TurtleCommand, TurtleStitchMode}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.{BeDefineClass, BeDefineFunction, KnownBeDefineStructures}
import it.evadid.vm.code.usage.BeFunctionCall
import it.evadid.vm.naming.{BeEntityName, KnownBeEntityNames, NamingStyle}
import it.evadid.vm.types.{BeChildInfo, BeChildRole, BeDataType, BeScope}
import it.evadid.vm.code.tree.BeExpressionReference
import munit.FunSuite

class CanonicalFunctionResolutionSpec extends FunSuite {
  private def calls(source: String): List[BeFunctionCall] = {
    val tree = ReadText.pythonProgram(source, KnownDependencies.libraries).fullProgram
      .recToTree(false, BeChildInfo(BeChildRole.NoRole, BeScope.GlobalScope()))
    tree.values.collect { case BeExpressionReference(_, call: BeFunctionCall) => call }.toList
  }
  private def name(call: BeFunctionCall): String = call.funcDef.functionTypeInfo.displayName.universalInterpretation()

  private def method(name: String): Option[BeDefineFunction] = IntrinsicSpellings.named(name).flatMap(_.definition)

  test("text and entity aliases reuse the prepared turtle names and methods") {
    val forward = method("forward").get
    List("fd", "forward", "turtle.fd", "Turtle.forward").foreach { alias =>
      assert(IntrinsicSpellings.named(alias).get.name eq forward.functionTypeInfo.displayName)
      assert(method(alias).get eq forward)
      assert(TurtleIntrinsics.canonical(BeEntityName.fromLiteral(alias)) eq forward.functionTypeInfo.displayName)
    }
    assertEquals(IntrinsicSpellings.named("turtle.turnRight").map(_.name.universalInterpretation()), Some("right"))
    List("robot.forward", "my_turtle.fd", "unknown", "turtle.forward.extra").foreach { unknown =>
      assertEquals(IntrinsicSpellings.named(unknown), None)
    }
  }

  test("the known-definition registry and typed commands share one turtle definition") {
    val cls = TurtleFunctionality.turtleClass
    assert(KnownBeDefineStructures.byName("turtle").collectFirst { case c: BeDefineClass => c }.get eq cls)
    assert(cls.staticInformationExpression.syntaxErrors.isEmpty)
    cls.methods.foreach { turtleMethod =>
      assert(method(turtleMethod.functionTypeInfo.displayName.universalInterpretation()).get eq turtleMethod)
      assert(turtleMethod.functionTypeInfo.isMethodInClass.nonEmpty)
    }
    assert(TurtleCommand.Forward(1).name eq IntrinsicSpellings.named("fd").get.name)
    assert(TurtleStitchMode.Running.name eq IntrinsicSpellings.named("running_stitch").get.name)
  }

  test("each language spells turtle commands and console output through the intrinsic table") {
    assertEquals(IntrinsicSpellings.spelling(Python, Seq("turtle", "pen_up"), 0), Some(Seq("turtle", "penup")))
    assertEquals(IntrinsicSpellings.spelling(Java, Seq("turtle", "right"), 1), Some(Seq("Turtle", "turnRight")))
    assertEquals(IntrinsicSpellings.spelling(SnapLanguage, Seq("turtle", "right"), 1), Some(Seq("turn")))
    assertEquals(IntrinsicSpellings.spelling(SnapLanguage, Seq("turtle", "speed"), 1), None)
    assertEquals(IntrinsicSpellings.spelling(Java, Seq("print_to_err"), 1), Some(Seq("System", "err", "println")))
    assertEquals(IntrinsicSpellings.spelling(SnapLanguage, Seq("print"), 1), Some(Seq("bubble")))
    assertEquals(IntrinsicSpellings.spelling(Java, Seq("print_inline"), 1), Some(Seq("System", "out", "print")))
    assertEquals(IntrinsicSpellings.spelling(Java, Seq("print_inline_to_err"), 1), Some(Seq("System", "err", "print")))
    assertEquals(IntrinsicSpellings.spelling(SnapLanguage, Seq("print_inline"), 1), None)
    // Themes the binder reads by name are only written.
    assert(IntrinsicSpellings.of(Java, Seq("Turtle", "turnRight")).isEmpty)
  }

  test("Python calls bind to typed turtle methods under their source aliases") {
    val parsed = calls("fd(10)\nturtle.forward(20)\nrt(90)")
    assertEquals(parsed.map(name).sorted, List("forward", "forward", "right"))
    parsed.foreach { call =>
      assert(call.funcDef eq method(name(call)).get)
      assertEquals(call.funcDef.inputs.map(_.variableType), List(BeDataType.Numeric))
    }
  }

  test("source declarations and recursive calls retain their names even before a definition") {
    val parsed = calls("fd(2)\ndef fd(n):\n    if n > 0:\n        fd(n - 1)\nfd(1)")
    val userCalls = parsed.filter(call => name(call) == "fd")
    assertEquals(userCalls.size, 3)
    assert(!parsed.exists(call => name(call) == "forward"))
    assert(userCalls.forall(_.funcDef.functionTypeInfo.isMethodInClass.isEmpty))
  }

  test("source classes and callable parameters shadow qualified and cached turtle names") {
    val sourceClass = calls("Turtle.forward(1)\nclass Turtle:\n    @staticmethod\n    def forward(n):\n        pass")
    assert(sourceClass.exists(call => name(call) == "forward"))
    assert(sourceClass.forall(call => !TurtleFunctionality.isTurtleMethod(call.funcDef)))
    val parsed = calls("fd(1)\ndef apply(fd):\n    fd(2)\nfd(3)")
    assertEquals(parsed.map(name).sorted, List("fd", "forward", "forward"))
  }

  test("explicit supplied definitions retain their multilingual names") {
    val translated = BeEntityName.fromMapInCodeNotation(Map(English -> "advance", German -> "vorwärts"))
    val definition = BeDefineFunction(Nil, None, BeExpression.pass, BeDefineFunction.functionInfo(translated))
    val context = SymbolTable.ParseContext.initial(SymbolTable.CurrentlyKnownStructures.fromKnown(
      Seq(SymbolTable.KnownStructure.Function("fd", definition))), it.evadid.vm.conversion.dependencies.KnownDependencies.libraries)
    val (resolved, _) = context.resolveFunction("fd", 0)
    assert(resolved eq definition)
    assertEquals(resolved.functionTypeInfo.displayName.getNameIn(German, NamingStyle.SnakeCase), "vorwärts")
  }

  test("system printing aliases share a canonical name while user printing definitions remain user-owned") {
    List("print", "println", "System.out.println").foreach { alias =>
      assert(IntrinsicSpellings.named(alias).get.name eq SystemIntrinsics.print)
      assert(KnownBeEntityNames.byName(alias).get eq SystemIntrinsics.print)
    }
    val parsed = calls("print(1)\nprintln(2)\nSystem.out.println(3)")
    assert(parsed.forall(_.funcDef.intrinsic.contains(it.evadid.vm.code.defining.BeIntrinsic.Print)))
    assert(parsed.forall(_.target.isInstanceOf[it.evadid.vm.code.usage.BeCallTarget.StaticMethod]))
    assert(parsed.forall(_.funcDef.functionTypeInfo.isMethodInClass.exists(_.name.universalInterpretation() == "SystemFunctionality")))
    val userCalls = calls("def println(n):\n    println(n)\nprintln(1)")
    assertEquals(userCalls.map(name), List("println", "println"))
  }

  test("binding variable argument counts never mutates the shared class signature") {
    val signature = method("circle").get
    val parsed = calls("circle(10, 180)\ncircle(20)\nrunning_stitch()")
    assertEquals(signature.inputs.size, 1)
    assertEquals(parsed.find(call => name(call) == "running_stitch").get.parameterValueMap.size, 0)
    assertEquals(method("running_stitch"), None)
  }
  test("a user class named turtle cannot acquire native library semantics") {
    val parsed = calls("class turtle:\n    @staticmethod\n    def forward(n: float):\n        pass\nturtle.forward(5)\n")
    assertEquals(parsed.size, 1)
    assert(!TurtleFunctionality.isTurtleMethod(parsed.head.funcDef))
  }

  test("printing aliases and user print functions keep separate semantics through Java") {
    val builtin = ProgrammingState.fromRaw("print(3)\n", Python, KnownDependencies.libraries)
    assert(builtin.toJavaCode.contains("System.out.println(3);"), builtin.toJavaCode)
    assertEquals(builtin.toJavaState.toPythonCode.trim, builtin.toBeExpression.toPythonCode.trim)
    val user = ProgrammingState.fromRaw(
      "def print(value: float):\n    forward(value)\nprint(3)\n", Python, KnownDependencies.libraries)
    assert(!user.toJavaCode.contains("System.out.println"), user.toJavaCode)
    assertEquals(user.toJavaState.toPythonCode.trim, user.toBeExpression.toPythonCode.trim)
  }

  test("Java rejects a user class that would hide native turtle operations") {
    val source = ProgrammingState.fromRaw(
      "class Turtle:\n    pass\nforward(3)\n", Python, KnownDependencies.libraries)
    val result = ProgrammingStateConverter.convertToLanguage(source, it.evadid.core.datastructures.language.AppLanguage.Java)
    assert(result.toOption.isEmpty)
    assert(result.messages.exists(_.text.contains("conflicts")))
  }

}
