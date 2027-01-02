package it.evadid.vm.conversion.javacode

import it.evadid.vm.conversion.layer.{Messages}
import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.conversion.writing.{ErrorKindsWritten, NamesKeptApart, PositionsFromEnd, TypedLanguagePatterns, WritingPattern}

/** What Java cannot hold as the shared tree has it: changes [[BeToJava]] makes as it writes, as only it knows the
  * values' types and the scope there, and reports where it makes them; and what it writes as it stands although Java means
  * something else ([[PositionsFromEnd]]), which a step before it reports.
  */
private[conversion] object JavaWritingPatterns {
  /** `System.out.println(a + " " + b)`. */
  val PrintedValuesJoined: TypedLanguagePatterns.PrintedValuesJoined = TypedLanguagePatterns.PrintedValuesJoined(Java, "java")

  /** `for (int i2 = 0; …) { i = i2; …`. */
  val LoopVariablesKept: TypedLanguagePatterns.LoopVariablesKept = TypedLanguagePatterns.LoopVariablesKept(Java, "java")

  val UntypedAsObject: TypedLanguagePatterns.UntypedWritten = TypedLanguagePatterns.UntypedWritten(Java, "java-untyped-as-object", "Object")

  val InheritedConstructorWritten: TypedLanguagePatterns.InheritedConstructorWritten = TypedLanguagePatterns.InheritedConstructorWritten(Java, "java")

  /** Java's keywords and library names among the program's names ([[NamesKeptApart]]): a class `math` is `Math_`. */
  val NamesKeptApart: NamesKeptApart = new NamesKeptApart(Java, "Java") {
    override val id = "java-names-kept-apart"
  }

  /** Java stops the program at a negative position (`xs.get(-1)`). */
  val PositionsFromEnd: PositionsFromEnd = new PositionsFromEnd(Java, "java", Messages("PositionFromEndStops", _))

  /** Java's patterns, in the order the catalogue lists them. */
  val all: Vector[WritingPattern] = Vector(PrintedValuesJoined, LoopVariablesKept, NamesKeptApart, UntypedAsObject, InheritedConstructorWritten, PositionsFromEnd,
    ErrorKindsWritten(Java, "java"))
}
