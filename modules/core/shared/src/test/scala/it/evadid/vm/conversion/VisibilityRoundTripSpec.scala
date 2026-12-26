package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.{EvaLanguage, Java, Python, SnapLanguage}
import it.evadid.vm.code.defining.{BeDefineClass, BeVisibility}
import it.evadid.vm.state.*
import it.evadid.vm.state.ProgramFixtures.convertedAllowingLoss
import munit.FunSuite
import it.evadid.core.datastructures.language.MapTexts.getInLanguage

/** Classes and class members keep their visibility through every language that can show it: Java's modifiers, Python's
  * name prefixes, Snap's meta information. What Python cannot show (package-private members, a class's visibility) is
  * lost when writing Python, with a warning, and stays lost: the written text is all that is read back.
  */
class VisibilityRoundTripSpec extends FunSuite {
  private def classes(state: ProgrammingState): Seq[BeDefineClass] =
    state.toBeExpression.expression.subtree.collect { case owner: BeDefineClass => owner }.toSeq

  /** Every class and member of a class with its visibility, by class (and member) name. */
  private def visibilities(state: ProgrammingState): Map[String, BeVisibility] = classes(state).flatMap { owner =>
    val name = owner.name.spelling()
    Seq(name -> owner.visibility) ++ (owner.attributes ++ owner.staticAttributes).map(attribute => s"$name.${attribute.name.spelling()}" -> attribute.visibility) ++
      owner.methods.flatMap(method => method.functionTypeInfo.isNamed.map(found => s"$name.${found.spelling()}" -> method.visibility))
  }.toMap

  /** The writing patterns converting `state` to `language` applied, by id, with their English messages. */
  private def warned(state: ProgrammingState, language: AppLanguage.ProgrammingLanguage): Vector[(String, String)] =
    ProgrammingStateConverter.convertToLanguage(state, language).appliedPatterns.filter(_.relevant).collect {
      case applied if applied.patternId.value.startsWith("python-") =>
        applied.patternId.value -> applied.description.getInLanguage(AppLanguage.English)
    }

  private def lostInPython(visible: Map[String, BeVisibility]): Map[String, BeVisibility] = visible.map {
    case (name, BeVisibility.Package) if name.contains('.') => name -> BeVisibility.Public
    case (name, _) if !name.contains('.') => name -> BeVisibility.Package
    case other => other
  }

  private val python = ProgrammingState.fromRaw(
    "class Robot:\n    def __init__(self):\n        self.__secret = 1\n        self._shared = 2\n        self.open = 3\n" +
      "    def __hide(self):\n        return self.__secret\n    def _help(self):\n        return self._shared\n    def show(self):\n        return self.__hide()\n" +
      "r = Robot()\nprint(r.show())\n", Python)
  private val java = ProgrammingState.fromRaw(
    "public class Main { public static void main(String[] args) { Robot r = new Robot(); System.out.println(r.show()); } }\n" +
      "class Robot { private int secret = 1; protected int shared = 2; int near = 3; public int open = 4;\n" +
      "  private int hide() { return secret; } int help() { return near; } public int show() { return hide(); } }", Java)

  test("Python's prefixes are the members' visibility; the names lose them") {
    assertEquals(visibilities(python), Map("Robot.secret" -> BeVisibility.Private, "Robot.shared" -> BeVisibility.Protected,
      "Robot.open" -> BeVisibility.Public, "Robot.hide" -> BeVisibility.Private, "Robot.help" -> BeVisibility.Protected,
      "Robot.show" -> BeVisibility.Public, "Robot" -> BeVisibility.Package))
    val printed = convertedAllowingLoss(python, Python).toString
    assert(printed.contains("self.__secret = 1") && printed.contains("def __hide(self)") && printed.contains("self.__hide()") &&
      printed.contains("def _help(self)") && printed.contains("self._shared"), printed)
    val asJava = convertedAllowingLoss(python, Java).toString
    assert(asJava.contains("private int secret;") && asJava.contains("protected int shared;") &&
      "private \\w+ hide\\(\\)".r.findFirstIn(asJava).nonEmpty && "public \\w+ show\\(\\)".r.findFirstIn(asJava).nonEmpty, asJava)
  }

  test("Java's modifiers are the members' visibility, no modifier package-private") {
    assertEquals(visibilities(java), Map("Robot.secret" -> BeVisibility.Private, "Robot.shared" -> BeVisibility.Protected,
      "Robot.near" -> BeVisibility.Package, "Robot.open" -> BeVisibility.Public, "Robot.hide" -> BeVisibility.Private,
      "Robot.help" -> BeVisibility.Package, "Robot.show" -> BeVisibility.Public, "Robot" -> BeVisibility.Package))
    val printed = convertedAllowingLoss(java, Java).toString
    assert(printed.contains("class Robot") && !printed.contains("public class Robot"), printed)
    assert(printed.contains("private int secret") && printed.contains("int near") && !printed.contains("public int near"), printed)
  }

  // Snap holds only classes of static members, so these programs of objects do not convert to it.
  test("every visibility survives the routes through every language that shows it") {
    for start <- Seq(python, java); language <- Seq(Python, Java, EvaLanguage) if !(start == java && language == Python) do
      assertEquals(visibilities(convertedAllowingLoss(convertedAllowingLoss(start, language), start.associatedLanguage)), visibilities(start), s"${start.associatedLanguage} via $language")
  }

  test("Java → Python → Java: package-private members are lost with a warning and stay public") {
    assertEquals(visibilities(convertedAllowingLoss(convertedAllowingLoss(java, Python), Java)), lostInPython(visibilities(java)))
    assertEquals(warned(java, Python), Vector(
      "python-package-members-public" -> "Python cannot show package-private members: Robot.near is written as a public member and stays public.",
      "python-package-members-public" -> "Python cannot show package-private members: Robot.help() is written as a public member and stays public."))
    // The Python text is all that is kept: nothing else remembers the members' former visibility.
    val asPython = convertedAllowingLoss(java, Python).asInstanceOf[ProgrammingStateTextBased]
    assertEquals(visibilities(asPython), visibilities(ProgrammingState.fromRaw(asPython.moduleTexts.head, Python)))
  }

  test("Java's global code is public class Main: public survives Python, also beside other classes") {
    val start = "public class Main {\n    public static void main(String[] args) {\n        System.out.println(1);\n    }\n}"
    val beside = "public class Robot {\n    int x = 1;\n}\n\npublic class Main {\n    public static void main(String[] args) {\n" +
      "        System.out.println(new Robot().x);\n    }\n}"
    for source <- Seq(start, beside, start.replace("public class Main", "class Main")) do {
      val java = ProgrammingState.fromRaw(source, Java)
      val asPython = ProgrammingStateConverter.convertToLanguage(java, Python)
      assert(!asPython.losesFunctionality, asPython.diagnostics.map(_.text))
      val back = ProgrammingStateConverter.convertToLanguage(asPython.orThrow, Java)
      assert(!back.losesFunctionality, back.diagnostics.map(_.text))
      assert(back.orThrow.toString.contains("public class Main {\n    public static void main(String[] unusableArgs)"), back.orThrow.toString)
      assertEquals(visibilities(back.orThrow), lostInPython(visibilities(java)))
    }
    // Global code needs nothing; the public class and its package-private field are lost with a warning each.
    assertEquals(warned(ProgrammingState.fromRaw(start, Java), Python), Vector.empty)
    assertEquals(warned(ProgrammingState.fromRaw(beside, Java), Python).map(_._1), Vector("python-package-members-public", "python-class-visibility-dropped"))
    assertEquals(warned(ProgrammingState.fromRaw(beside, Java), Python).last._2,
      "Python cannot show a class's visibility: public class Robot is written without it and becomes package-private.")
  }

  test("static members keep their visibility through Snap, which keeps it in its meta information") {
    val statics = ProgrammingState.fromRaw("public class Main {\n  public static void main(String[] args) { Counter.tick(); }\n}\n" +
      "public class Counter {\n  private static int count = 0;\n  static int step = 1;\n  public static void tick() { count = count + step; }\n}", Java)
    assertEquals(visibilities(statics), Map("Counter.count" -> BeVisibility.Private, "Counter.step" -> BeVisibility.Package,
      "Counter.tick" -> BeVisibility.Public, "Counter" -> BeVisibility.Public))
    for language <- Seq(SnapLanguage, EvaLanguage) do
      assertEquals(visibilities(convertedAllowingLoss(convertedAllowingLoss(statics, language), Java)), visibilities(statics), s"via $language")
    assertEquals(visibilities(convertedAllowingLoss(convertedAllowingLoss(statics, Python), Java)), lostInPython(visibilities(statics)))
    assertEquals(warned(statics, Python).map(_._1), Vector("python-package-members-public", "python-class-visibility-dropped"))
  }
}
