package it.evadid.vm.conversion.binding

import it.evadid.vm.code.defining.{BeFunctionKind, BeFunctionSignature, BeIntrinsic, SharedFunction}
import it.evadid.vm.state.ProgramFixtures

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.ReadText

import it.evadid.vm.conversion.dependencies.{KnownDependencies}

import it.evadid.vm.execution.turtle.TurtleOperations


import it.evadid.vm.conversion.binding.SymbolTable
import it.evadid.core.datastructures.language.AppLanguage.{Java, Python, SnapLanguage}
import it.evadid.vm.conversion.intrinsics.{SharedOperation, SharedOperations, SourceForm, SystemIntrinsics, TurtleIntrinsics}
import it.evadid.core.datastructures.language.AppLanguage.{English, German}
import it.evadid.vm.execution.turtle.{TurtleCommand, TurtleStitchMode}
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.usage.{BeFunctionCall}
import it.evadid.vm.naming.{BeEntityName, NamingStyle}
import it.evadid.vm.types.{BeChildInfo, BeChildRole, BeDataType, BeScope}
import munit.FunSuite
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.MapTexts.english

class CanonicalFunctionResolutionSpec extends FunSuite {
  private def calls(source: String): List[BeFunctionCall] = {
    ReadText.pythonProgram(source, KnownDependencies.libraries).fullProgram.subtree
      .collect { case call: BeFunctionCall => call }.toList
  }

  private def name(call: BeFunctionCall): String = call.signature.universalName

  private def method(name: String): Option[BeFunctionSignature] = SharedOperations.named(name).flatMap(_.definition)

  test("text and entity aliases reuse the prepared turtle names and methods") {
    val forward = method("forward").get
    List("fd", "forward", "turtle.fd", "Turtle.forward").foreach { alias =>
      assert(SharedOperations.named(alias).get.name eq forward.name)
      assert(method(alias).get eq forward)
      assert(TurtleIntrinsics.canonical(BeEntityName.fromLiteral(alias)) eq forward.name)
    }
    assertEquals(SharedOperations.named("turtle.turnRight").map(_.name.universalInterpretation()), Some("right"))
    List("robot.forward", "my_turtle.fd", "unknown", "turtle.forward.extra").foreach { unknown =>
      assertEquals(SharedOperations.named(unknown), None)
    }
  }

  test("typed commands share one turtle definition") {
    val cls = TurtleOperations.turtleClass
    cls.methods.foreach { turtleMethod =>
      assert(method(turtleMethod.signature.universalName).get eq turtleMethod.signature)
      assert(turtleMethod.signature.owner.nonEmpty)
    }
    assert(TurtleCommand.Forward(1).name eq SharedOperations.named("fd").get.name)
    assert(TurtleStitchMode.Running.name eq SharedOperations.named("running_stitch").get.name)
  }

  test("each language writes turtle commands and console output as the operation's notation says") {
    def path(language: AppLanguage.ProgrammingLanguage, operation: Option[SharedOperation]) =
      operation.flatMap(_.written(language)).collect { case SourceForm.Call(path, _) => path }
    def written(language: AppLanguage.ProgrammingLanguage, intrinsic: BeIntrinsic) = path(language, SharedOperations.of(intrinsic))
    def turtle(language: AppLanguage.ProgrammingLanguage, name: String) =
      path(language, method(name).flatMap(SharedFunction.of).flatMap(SharedOperations.of))
    assertEquals(turtle(Python, "pen_up"), Some(Seq("turtle", "penup")))
    assertEquals(turtle(Java, "right"), Some(Seq("Turtle", "turnRight")))
    assertEquals(turtle(SnapLanguage, "right"), Some(Seq("turn")))
    assertEquals(turtle(SnapLanguage, "speed"), None)
    assertEquals(written(Java, BeIntrinsic.PrintErr), Some(Seq("System", "err", "println")))
    assertEquals(written(SnapLanguage, BeIntrinsic.Print), Some(Seq("bubble")))
    assertEquals(written(Java, BeIntrinsic.PrintInline), Some(Seq("System", "out", "print")))
    assertEquals(written(Java, BeIntrinsic.PrintInlineErr), Some(Seq("System", "err", "print")))
    assertEquals(written(SnapLanguage, BeIntrinsic.PrintInline), None)
    // Themes the binder reads by name are only written.
    assert(!SharedOperations.spells(Java, Seq("Turtle", "turnRight")))
  }

  test("Python calls bind to typed turtle methods under their source aliases") {
    val parsed = calls("fd(10)\nturtle.forward(20)\nrt(90)")
    assertEquals(parsed.map(name).sorted, List("forward", "forward", "right"))
    parsed.foreach { call =>
      assert(call.signature eq method(name(call)).get)
      assertEquals(call.signature.inputs.map(_.variableType), List(BeDataType.Numeric))
    }
  }

  test("source declarations and recursive calls retain their names even before a definition") {
    val parsed = calls("fd(2)\ndef fd(n):\n    if n > 0:\n        fd(n - 1)\nfd(1)")
    val userCalls = parsed.filter(call => name(call) == "fd")
    assertEquals(userCalls.size, 3)
    assert(!parsed.exists(call => name(call) == "forward"))
    assert(userCalls.forall(_.signature.owner.isEmpty))
  }

  test("source classes and callable parameters shadow qualified and cached turtle names") {
    val sourceClass = calls("Turtle.forward(1)\nclass Turtle:\n    @staticmethod\n    def forward(n):\n        pass")
    assert(sourceClass.exists(call => name(call) == "forward"))
    assert(sourceClass.forall(call => !TurtleOperations.isTurtleMethod(call.signature)))
    val parsed = calls("fd(1)\ndef apply(fd):\n    fd(2)\nfd(3)")
    assertEquals(parsed.map(name).sorted, List("fd", "forward", "forward"))
  }

  test("explicit supplied definitions retain their multilingual names") {
    val translated = BeEntityName.fromMapInCodeNotation(Map(English -> "advance", German -> "vorwärts"))
    val definition = BeFunctionSignature.function(translated, Nil)
    val context = SymbolTable.ParseContext.initial(SymbolTable.CurrentlyKnownStructures.fromKnown(
      Seq(SymbolTable.KnownStructure.Function("fd", definition))), KnownDependencies.libraries)
    val (resolved, _) = context.resolveFunction("fd", 0)
    assert(resolved eq definition)
    assertEquals(resolved.name.getNameIn(German, NamingStyle.SnakeCase), "vorwärts")
  }

  test("system printing aliases share a canonical name while user printing definitions remain user-owned") {
    List("print", "println", "System.out.println").foreach { alias =>
      assert(SharedOperations.named(alias).get.name eq SystemIntrinsics.print)
    }
    val parsed = calls("print(1)\nprintln(2)\nSystem.out.println(3)")
    assert(parsed.forall(_.signature.intrinsic.contains(BeIntrinsic.Print)))
    assert(parsed.forall(_.signature.kind.isInstanceOf[BeFunctionKind.StaticMethod]))
    assert(parsed.forall(_.signature.owner.exists(_.name.universalInterpretation() == "SystemFunctionality")))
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
    assert(!TurtleOperations.isTurtleMethod(parsed.head.signature))
  }

  test("printing aliases and user print functions keep separate semantics through Java") {
    val builtin = ProgramFixtures.python("print(3)\n")
    assert(builtin.toJavaCode.contains("System.out.println(3);"), builtin.toJavaCode)
    assertEquals(builtin.toJavaState.toPythonCode.trim, builtin.toBeExpression.toPythonCode.trim)
    val user = ProgramFixtures.python(
      "from turtle import *\n\ndef print(value: float):\n    forward(value)\nprint(3)\n")
    assert(!user.toJavaCode.contains("System.out.println"), user.toJavaCode)
    assertEquals(user.toJavaState.toPythonCode.trim, user.toBeExpression.toPythonCode.trim)
  }

  test("Java rejects a user class that would hide native turtle operations") {
    val source = ProgramFixtures.python(
      "class Turtle:\n    pass\nforward(3)\n")
    val result = ProgrammingStateConverter.convertToLanguage(source, AppLanguage.Java)
    assert(result.toOption.isEmpty)
    assert(result.messages.exists(_.english.contains("conflicts")))
  }

}
