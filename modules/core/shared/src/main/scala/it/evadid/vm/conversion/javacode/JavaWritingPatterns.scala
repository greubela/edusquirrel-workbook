package it.evadid.vm.conversion.javacode

import it.evadid.vm.diagnostics.Diagnostic
import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.core.datastructures.language.LanguageMap
import it.evadid.vm.conversion.layer.{Messages}
import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.vm.conversion.writing.{ErrorKindsWritten, NamesKeptApart, PositionsFromEnd, TurtleDoneLeftOut, WritingPattern}

/** What Java cannot hold as the shared tree has it: changes [[BeToJava]] makes as it writes, as only it knows the
  * values' types and the scope there, and reports where it makes them; and what it writes as it stands although Java means
  * something else ([[PositionsFromEnd]]), which a step before it reports.
  */
private[conversion] object JavaWritingPatterns {
  /** Java's `System.out.println` prints one value: printing several values (Python's `print(a, b)`) is written as one
    * text joined with spaces (`a + " " + b`), which reads back as printing one text.
    */
  object PrintedValuesJoined extends WritingPattern {
    override val id = "java-printed-values-joined"
    override val relevant = true

    /** A print of `count` values, joined. */
    def joined(count: Int): Diagnostic = applied(Messages("PrintedValuesJoined", Messages.number(count)))
  }

  /** Java's loop variable exists only in its loop, while the shared tree (as Python) keeps it: a loop whose variable is
    * declared before it (or used after it, which is then declared before the loop with a default) counts with a fresh
    * variable (`i2`) copied into the variable at the start of each pass; Java's reader reads the copy back as the loop
    * over the variable.
    */
  object LoopVariablesKept extends WritingPattern {
    override val id = "java-loop-variable-kept"
    override val relevant = true

    /** The loop over `name` counting with `counter`. */
    def counted(name: String, counter: String): Diagnostic = applied(Messages("LoopVariableKept", Messages.code(name), Messages.code(counter)))
  }

  /** A parameter or result whose values agree on no type ([type inference](../../../../../../../../../docs/architecture/type-inference.md),
    * T3) is written as `Object`, which reads back untyped.
    */
  object UntypedAsObject extends WritingPattern {
    override val id = "java-untyped-as-object"
    override val relevant = true

    /** The parameter or result `name` (a result as `f()`), written as `Object`. */
    def written(name: String): Diagnostic = applied(Messages("UntypedAsObject", Messages.code(name)))
  }

  /** Java hands on no constructor: a class without its own, whose superclass's takes values, is written with one that passes
    * them on, `Katze(String name) { super(name); }`.
    */
  object InheritedConstructorWritten extends WritingPattern {
    override val id = "java-inherited-constructor-written"
    override val relevant = true

    def written(className: String): Diagnostic = applied(Messages("JavaInheritedConstructorWritten", Messages.code(className)))
  }

  /** Java's keywords and library names among the program's names ([[NamesKeptApart]]): a class `math` is `Math_`. */
  val NamesKeptApart: NamesKeptApart = new NamesKeptApart(Java, "Java") {
    override val id = "java-names-kept-apart"
  }

  /** Java stops the program at a negative position (`xs.get(-1)`). */
  val PositionsFromEnd: PositionsFromEnd = new PositionsFromEnd(Java, "java", Messages("PositionFromEndStops", _))

  /** Java's patterns, in the order the catalogue lists them. */
  val all: Vector[WritingPattern] = Vector(PrintedValuesJoined, LoopVariablesKept, NamesKeptApart, UntypedAsObject, InheritedConstructorWritten, PositionsFromEnd,
    new TurtleDoneLeftOut(Java, "java"), ErrorKindsWritten(Java, "java"))
}
