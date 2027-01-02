package it.evadid.vm.conversion.dependencies

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.intrinsics.{SharedOperations, SourceForm}
import it.evadid.vm.conversion.views.LibraryUmlClasses
import it.evadid.vm.modules.RobotFunctionality
import it.evadid.vm.uml.UmlVisibility
import munit.FunSuite

/** The libraries' files and the shared operations describe one API: every call an operation is written as into a library's
  * class or module exists in that library's file, with a fitting number of parameters, so the class diagrams show
  * what programs call.
  */
class LibraryFileSpec extends FunSuite {
  private final case class Written(path: Seq[String], takes: Int => Boolean)

  private def written(language: ProgrammingLanguage): Seq[Written] = SharedOperations.themes.flatMap(_.operations).flatMap(operation =>
    operation.written(language).collect { case SourceForm.Call(path, _) => Written(path, operation.takes) })

  test("pi, rounding and integer random draws show the real library APIs") {
    val math = LibraryUmlClasses(Python, KnownDependencies.math)
    assertEquals(math.map(_.name), Vector("math"))
    assert(math.head.attributes.exists(_.name == "pi"))
    assert(math.head.functions.exists(_.name == "floor"))
    val random = LibraryUmlClasses(Python, KnownDependencies.random)
    assertEquals(random.map(_.name), Vector("random"))
    assert(random.head.functions.exists(_.name == "randint"))
    val javaMath = LibraryUmlClasses(Java, KnownDependencies.math)
    assert(javaMath.head.attributes.exists(_.name == "PI"))
  }

  test("every Java call written into a library class exists in its file") {
    val classes = KnownDependencies.all.flatMap(_.filesIn(Java)).flatMap(stub =>
      ProgrammingStateConverter.source(stub.text, Java).declarations.classes).map(owner => owner.name -> owner).toMap

    def has(owner: String, method: String, takes: Int => Boolean) = classes.get(owner).exists(_.functions.exists(function =>
      function.name == method && takes(function.parameters.size)))

    val calls = written(Java).filter(call => classes.contains(call.path.head))
    assert(calls.exists(_.path == Seq("Turtle", "forward")) && calls.exists(_.path == Seq("System", "out", "println")), calls.map(_.path).toString)
    val missing = calls.filterNot(call => call.path match {
      case Seq(owner, method) => has(owner, method, call.takes)
      case Seq(owner, field, method) => classes(owner).attributes.find(_.name == field).exists(value => has(value.typeText.getOrElse(""), method, call.takes))
      case _ => false
    })
    assertEquals(missing.map(_.path.mkString(".")), Nil)
  }

  test("every Python call written into a library module exists in its file") {
    val modules = KnownDependencies.all.flatMap(_.filesIn(Python)).map(file => file.name ->
      ProgrammingStateConverter.source(file.text, Python).declarations.functions).toMap

    def fits(parameters: Seq[String], takes: Int => Boolean) =
      (parameters.count(parameter => !parameter.contains("=") && !parameter.startsWith("*")) to parameters.size).forall(takes)

    val calls = written(Python).filter(call => call.path.size == 2 && modules.contains(call.path.head))
    assert(calls.exists(_.path == Seq("turtle", "penup")), calls.map(_.path).toString)
    val missing = calls.filterNot(call => modules(call.path.head).exists(function =>
      function.name == call.path(1) && fits(function.parameters.map(_.text), call.takes)))
    assertEquals(missing.map(_.path.mkString(".")), Nil)
  }

  test("the robot's box offers its commands and questions, and no box shows its private classes") {
    Seq(Java, Python).foreach { language =>
      val box = LibraryUmlClasses(language, KnownDependencies.robot)
      assertEquals(box.map(_.name), Vector("Robot"), language.name)
      assertEquals(box.flatMap(_.members).filterNot(_.visibility == UmlVisibility.Private).size, RobotFunctionality.operations.size, language.name)
    }
  }
}
