package it.evadid.vm.conversion.writing

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.layer.Messages
import it.evadid.vm.diagnostics.Diagnostic

/** What the writers of the languages with types and variables of blocks (Java, Scala) change as they write, each
  * reported where it is made; every language names its own patterns by its `prefix`.
  */
private[conversion] object TypedLanguagePatterns {
  /** The language's output prints one value: printing several values (Python's `print(a, b)`) is written as one text
    * joined with spaces (`a + " " + b`), which reads back as printing one text.
    */
  final class PrintedValuesJoined(language: ProgrammingLanguage, prefix: String) extends WritingPattern {
    override val id = s"$prefix-printed-values-joined"
    override val relevant = true

    /** A print of `count` values, joined. */
    def joined(count: Int): Diagnostic = applied(Messages("PrintedValuesJoined", Messages.code(language.name), Messages.number(count)))
  }

  /** A loop's variable exists only in its loop, while the shared tree (as Python) keeps it: a loop whose variable is
    * declared before it (or used after it, which is then declared before the loop with a default) counts with a fresh
    * variable (`i2`) copied into the variable at the start of each pass; the language's reader reads the copy back as
    * the loop over the variable.
    */
  final class LoopVariablesKept(language: ProgrammingLanguage, prefix: String) extends WritingPattern {
    override val id = s"$prefix-loop-variable-kept"
    override val relevant = true

    /** The loop over `name` counting with `counter`. */
    def counted(name: String, counter: String): Diagnostic =
      applied(Messages("LoopVariableKept", Messages.code(language.name), Messages.code(name), Messages.code(counter)))
  }

  /** A parameter or result whose values agree on no type ([type inference](../../../../../../../../../docs/architecture/type-inference.md),
    * T3) is written as the language's type of any value, `anyType`, which reads back untyped.
    */
  final class UntypedWritten(language: ProgrammingLanguage, override val id: String, anyType: String) extends WritingPattern {
    override val relevant = true

    /** The parameter or result `name` (a result as `f()`), written as `anyType`. */
    def written(name: String): Diagnostic = applied(Messages("UntypedWritten", Messages.code(name), Messages.code(language.name), Messages.code(anyType)))
  }

  /** The language hands on no constructor: a class without its own, whose superclass's takes values, is written with one
    * that passes them on, Java's `Katze(String name) { super(name); }`.
    */
  final class InheritedConstructorWritten(language: ProgrammingLanguage, prefix: String) extends WritingPattern {
    override val id = s"$prefix-inherited-constructor-written"
    override val relevant = true

    def written(className: String): Diagnostic = applied(Messages("InheritedConstructorWritten", Messages.code(className), Messages.code(language.name)))
  }
}
