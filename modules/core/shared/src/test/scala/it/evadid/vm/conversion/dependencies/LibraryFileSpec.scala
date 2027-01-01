package it.evadid.vm.conversion.dependencies

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.intrinsics.{SharedOperations, SourceForm}
import it.evadid.vm.conversion.views.LibraryUmlClasses
import munit.FunSuite

/** The libraries' files and the shared operations describe one API: every call an operation is written as into a library's
  * class or module exists in that library's file, with a fitting number of parameters, so the class diagrams show
  * what programs call.
  */
class LibraryFileSpec extends FunSuite {
  private final case class Written(path: Seq[String], arity: Option[Int])

  private def written(language: ProgrammingLanguage): Seq[Written] = SharedOperations.themes.flatMap(_.operations).flatMap(operation =>
    operation.written(language).collect { case SourceForm.Call(path, _) => Written(path, operation.arity) })

  test("pi, rounding and integer random draws show the real library APIs") {
    val math = LibraryUmlClasses(Python, KnownDependencies.signedRemainderImport)
    assertEquals(math.map(_.name), Vector("math"))
    assert(math.head.attributes.exists(_.name == "pi"))
    assert(math.head.functions.exists(_.name == "floor"))
    val random = LibraryUmlClasses(Python, KnownDependencies.randomInteger)
    assertEquals(random.map(_.name), Vector("random"))
    assert(random.head.functions.exists(_.name == "randint"))
    val javaMath = LibraryUmlClasses(Java, KnownDependencies.signedRemainderImport)
    assert(javaMath.head.attributes.exists(_.name == "PI"))
  }

  test("every Java call written into a library class exists in its file") {
    val classes = KnownDependencies.all.flatMap(_.filesIn(Java)).flatMap(stub =>
      ProgrammingStateConverter.source(stub.text, Java).declarations.classes).map(owner => owner.name -> owner).toMap

    def has(owner: String, method: String, arity: Option[Int]) = classes.get(owner).exists(_.functions.exists(function =>
      function.name == method && arity.forall(_ == function.parameters.size)))

    val calls = written(Java).filter(call => classes.contains(call.path.head))
    assert(calls.exists(_.path == Seq("Turtle", "forward")) && calls.exists(_.path == Seq("System", "out", "println")), calls.map(_.path).toString)
    val missing = calls.filterNot(call => call.path match {
      case Seq(owner, method) => has(owner, method, call.arity)
      case Seq(owner, field, method) => classes(owner).attributes.find(_.name == field).exists(value => has(value.typeText.getOrElse(""), method, call.arity))
      case _ => false
    })
    assertEquals(missing.map(_.path.mkString(".")), Nil)
  }

  test("every Python call written into a library module exists in its file") {
    val modules = KnownDependencies.all.flatMap(_.filesIn(Python)).map(file => file.name ->
      ProgrammingStateConverter.source(file.text, Python).declarations.functions).toMap

    def fits(parameters: Seq[String], arity: Option[Int]) = arity.forall { count =>
      val required = parameters.count(parameter => !parameter.contains("=") && !parameter.startsWith("*"))
      count >= required && (count <= parameters.size || parameters.exists(_.startsWith("*")))
    }

    val calls = written(Python).filter(call => call.path.size == 2 && modules.contains(call.path.head))
    assert(calls.exists(_.path == Seq("turtle", "penup")), calls.map(_.path).toString)
    val missing = calls.filterNot(call => modules(call.path.head).exists(function =>
      function.name == call.path(1) && fits(function.parameters.map(_.text), call.arity)))
    assertEquals(missing.map(_.path.mkString(".")), Nil)
  }
}
