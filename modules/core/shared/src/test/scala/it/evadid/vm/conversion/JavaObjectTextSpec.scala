package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage.{Java, ProgrammingLanguage, Python}
import it.evadid.vm.diagnostics.DiagnosticKind
import it.evadid.vm.state.ProgrammingState
import munit.FunSuite

/** Objects written as text, which Java and Python do differently: reported on reading and on writing Java. */
class JavaObjectTextSpec extends FunSuite {
  private def java(statements: String): ProgrammingState = ProgrammingState.fromRaw(
    s"class Pet { String name; Pet(String name) { this.name = name; } }\npublic class Main { public static void main(String[] args) {\n" +
      s"Pet pet = new Pet(\"Mia\");\n$statements\n} }", Java)

  private def python(statement: String): ProgrammingState = ProgrammingState.fromRaw(
    s"class Pet:\n    def __init__(self, name: str):\n        self.name = name\n\npet = Pet(\"Mia\")\n$statement\n", Python)

  private def lines(changes: Seq[ConversionChange]): Seq[Option[Int]] = changes.filter(_.kind match {
    case DiagnosticKind.BehaviorDifference(id, _) => id.value == "java-object-as-text"
    case _ => false
  }).map(_.location.map(_.span.startLine))

  private def converting(state: ProgrammingState, target: ProgrammingLanguage): Seq[Option[Int]] =
    ProgrammingStateConverter.conversionAnalysis(state, Seq(target)).targets(target) match {
      case Consequence.Changes(found) => lines(found)
      case _ => Nil
    }

  private val petsOf = "java.util.List<Pet> pets = new java.util.ArrayList<>(); pets.add(pet);\n"

  test("Java: an object written as text is a difference at its line, also when the program is converted") {
    for (statements, line) <- Seq("System.out.println(pet);" -> 4, "String text = String.valueOf(pet);" -> 4, "String text = \"Pet: \" + pet;" -> 4,
      s"${petsOf}System.out.println(pets);" -> 5, "if (true) {\nSystem.out.println(pet);\n}" -> 5) do {
      assertEquals(lines(ProgrammingStateConverter.conversionAnalysis(java(statements), Nil).differences), Seq(Some(line)), statements)
      assertEquals(converting(java(statements), Python), Seq(Some(line)), statements)
    }
  }

  test("Java: texts, attributes and collections of texts are none") {
    for statements <- Seq("System.out.println(pet.name);", "String text = \"Pet: \" + pet.name;",
      "java.util.List<String> names = new java.util.ArrayList<>(); names.add(pet.name); System.out.println(names);") do
      assertEquals(lines(ProgrammingStateConverter.conversionAnalysis(java(statements), Nil).differences), Nil, statements)
  }

  test("Python: writing Java reports it, while the program itself behaves as written") {
    for statement <- Seq("print(pet)", "print([pet])", "print({\"a\": pet})", "print(f\"Pet: {pet}\")") do {
      assertEquals(lines(ProgrammingStateConverter.conversionAnalysis(python(statement), Nil).differences), Nil, statement)
      assertEquals(converting(python(statement), Java), Seq(None), statement)
    }
    for statement <- Seq("print(pet.name)", "try:\n    print(int(\"a\"))\nexcept ValueError as e:\n    print(e)\n    print(f\"Error: {e}\")") do
      assertEquals(converting(python(statement), Java), Nil, statement)
  }
}
