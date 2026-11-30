package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{EvaLanguage, Java, Python, SnapLanguage}
import it.evadid.vm.code.defining.{BeDefineClass, BeVisibility}
import it.evadid.workbook.interactions.programming.state.*
import munit.FunSuite

/** Classes and class members keep their visibility through every language: Java's modifiers, Python's name prefixes, and the
  * meta information of languages that cannot show a level.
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
  private def via(state: ProgrammingState, language: it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage): ProgrammingState =
    state.toBeExpression.convertToLanguage(language).finalState.get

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
    val printed = via(python, Python).toString
    assert(printed.contains("self.__secret = 1") && printed.contains("def __hide(self)") && printed.contains("self.__hide()") &&
      printed.contains("def _help(self)") && printed.contains("self._shared"), printed)
    val asJava = via(python, Java).toString
    assert(asJava.contains("private double secret;") && asJava.contains("protected double shared;") &&
      "private \\w+ hide\\(\\)".r.findFirstIn(asJava).nonEmpty && "public \\w+ show\\(\\)".r.findFirstIn(asJava).nonEmpty, asJava)
  }

  test("Java's modifiers are the members' visibility, no modifier package-private") {
    assertEquals(visibilities(java), Map("Robot.secret" -> BeVisibility.Private, "Robot.shared" -> BeVisibility.Protected,
      "Robot.near" -> BeVisibility.Package, "Robot.open" -> BeVisibility.Public, "Robot.hide" -> BeVisibility.Private,
      "Robot.help" -> BeVisibility.Package, "Robot.show" -> BeVisibility.Public, "Main.main" -> BeVisibility.Public,
      "Main" -> BeVisibility.Public, "Robot" -> BeVisibility.Package))
    val printed = via(java, Java).toString
    assert(printed.contains("public class Main") && printed.contains("\nclass Robot"), printed)
    assert(printed.contains("private int secret") && printed.contains("int near") && !printed.contains("public int near"), printed)
  }

  // Snap holds only classes of static members, so these programs of objects do not convert to it.
  test("every visibility survives the routes through every other language") {
    for start <- Seq(python, java); language <- Seq(Python, Java, EvaLanguage) do
      assertEquals(visibilities(via(via(start, language), start.associatedLanguage)), visibilities(start), s"${start.associatedLanguage} via $language")
  }

  test("static members keep their visibility through Snap, which keeps it in its meta information") {
    val statics = ProgrammingState.fromRaw("public class Main {\n  private static int count = 0;\n  static int step = 1;\n" +
      "  public static void main(String[] args) { tick(); }\n  private static void tick() { count = count + step; }\n}", Java)
    assertEquals(visibilities(statics), Map("Main.count" -> BeVisibility.Private, "Main.step" -> BeVisibility.Package,
      "Main.main" -> BeVisibility.Public, "Main.tick" -> BeVisibility.Private, "Main" -> BeVisibility.Public))
    for language <- Seq(SnapLanguage, Python, EvaLanguage) do
      assertEquals(visibilities(via(via(statics, language), Java)), visibilities(statics), s"via $language")
  }
}
