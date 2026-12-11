package it.evadid.vm.conversion.dependencies

import it.evadid.core.datastructures.language.AppLanguage.{Java, Python}
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.intrinsics.IntrinsicSpellings
import munit.FunSuite

/** The libraries' API stubs and the intrinsic table describe one API: every call the table writes into a library's
  * class or module exists in that library's stub, with a fitting number of parameters, so the class diagrams show
  * what programs call.
  */
class LibraryStubSpec extends FunSuite {
  private val spellings = IntrinsicSpellings.themes.flatMap(_.spellings)

  test("pi, rounding and integer random draws show the real library APIs") {
    val math = it.evadid.vm.conversion.views.LibraryUmlClasses(Python, KnownDependencies.signedRemainderImport)
    assertEquals(math.map(_.name), Vector("math"))
    assert(math.head.attributes.exists(_.name == "pi"))
    assert(math.head.functions.exists(_.name == "floor"))
    val random = it.evadid.vm.conversion.views.LibraryUmlClasses(Python, KnownDependencies.randomInteger)
    assertEquals(random.map(_.name), Vector("random"))
    assert(random.head.functions.exists(_.name == "randint"))
    val javaMath = it.evadid.vm.conversion.views.LibraryUmlClasses(Java, KnownDependencies.signedRemainderImport)
    assert(javaMath.head.attributes.exists(_.name == "PI"))
  }

  test("every Java call the table writes into a library class exists in its stub") {
    val classes = KnownDependencies.all.flatMap(KnownDependencies.api(_, Java)).flatMap(stub =>
      ProgrammingStateConverter.source(stub.text, Java).declarations.classes).map(owner => owner.name -> owner).toMap
    def has(owner: String, method: String, arity: Option[Int]) = classes.get(owner).exists(_.functions.exists(function =>
      function.name == method && arity.forall(_ == function.parameters.size)))
    val written = spellings.filter(spelling => spelling.language == Java && classes.contains(spelling.path.head))
    assert(written.exists(_.path == Seq("Turtle", "forward")) && written.exists(_.path == Seq("System", "out", "println")), written.map(_.path).toString)
    val missing = written.filterNot(spelling => spelling.path match {
      case Seq(owner, method) => has(owner, method, spelling.arity)
      case Seq(owner, field, method) => classes(owner).attributes.find(_.name == field).exists(value => has(value.typeText.getOrElse(""), method, spelling.arity))
      case _ => false
    })
    assertEquals(missing.map(_.path.mkString(".")), Nil)
  }

  test("every Python call the table writes into a library module exists in its stub") {
    val modules = KnownDependencies.all.flatMap(KnownDependencies.api(_, Python)).flatMap(stub => stub.module.map(_ ->
      ProgrammingStateConverter.source(stub.text, Python).declarations.functions)).toMap
    def fits(parameters: Seq[String], arity: Option[Int]) = arity.forall { count =>
      val required = parameters.count(parameter => !parameter.contains("=") && !parameter.startsWith("*"))
      count >= required && (count <= parameters.size || parameters.exists(_.startsWith("*")))
    }
    val written = spellings.filter(spelling => spelling.language == Python && spelling.path.size == 2 && modules.contains(spelling.path.head))
    assert(written.exists(_.path == Seq("turtle", "penup")), written.map(_.path).toString)
    val missing = written.filterNot(spelling => modules(spelling.path.head).exists(function =>
      function.name == spelling.path(1) && fits(function.parameters.map(_.text), spelling.arity)))
    assertEquals(missing.map(_.path.mkString(".")), Nil)
  }

  test("a class a library adds to a program is its stub and its exported code at once") {
    Seq(KnownDependencies.turtle, KnownDependencies.fetchText, KnownDependencies.textSplit).foreach { dependency =>
      assertEquals(dependency.definition(Java), KnownDependencies.api(dependency, Java).filter(_.exported).map(_.text).headOption)
    }
  }

  test("a library's Java class is the type its definition declares") {
    val defined = KnownDependencies.all.filter(_.definition(Java).isDefined)
    assert(defined.contains(KnownDependencies.turtle))
    defined.foreach(dependency => assertEquals(KnownDependencies.javaClass(dependency),
      ProgrammingStateConverter.source(dependency.definition(Java).get, Java).declarations.classes.headOption.map(_.name), dependency.toString))
    assertEquals(KnownDependencies.javaClass(KnownDependencies.fetchText), Some("Web"))
  }
}
