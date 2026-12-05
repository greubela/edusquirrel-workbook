package it.evadid.vm.analysis.feedback

import it.evadid.vm.conversion.views.PythonSourceFactsReading

/** What a Python text holds, as feedback checks it: read in the conversion package from its tree as the learner wrote
  * it, library code included ([[PythonSourceFactsReading]]), so comments, strings and layout never count as code, and a
  * line the grammar cannot read stays one statement. Each fact has this one reading, shared by the core
  * rules ([[PythonStaticRules]]) and the client's feedback.
  *
  * The grammar keeps some parts as text: decorators, type hints, f-string fields and unreadable lines. The names they
  * mention count as uses, so an import used only there is not reported unused.
  *
  * @param imports              each import statement's line and the names it binds (none for `from m import *`)
  * @param unusedImports        the names imports bind that the program never uses
  * @param functions            the module's functions (top-level `def`s), in source order
  * @param printCalls           calls of `print`
  * @param inputCalls           calls of `input`
  * @param sleepCalls           calls of `time.sleep` (also through an alias or as an imported `sleep`)
  * @param randomUses           uses of `random`'s members (`random.choice`, or `choice` imported from it)
  * @param passStatements       `pass` statements
  * @param endlessLoops         `while True:` loops
  * @param loopDepth            the deepest nesting of `for` and `while` loops (1 for a loop without a loop inside)
  * @param appendingNestedFor   whether a `for` loop holds a `for` loop that appends once and does not `break`
  * @param listComprehensions   whether a list comprehension is used
  * @param dictionariesOrSets   whether a dictionary or set is built: a display, comprehension or `dict`, `set`,
  *                             `frozenset`, `defaultdict` or `Counter` call
  * @param underscoreVariables  assignments to names starting with `_` (`_tmp = …`), with their lines
  * @param statementLines       the number of lines a statement other than a comment starts on
  */
final case class PythonSourceFacts(imports: Vector[PythonSourceFacts.Import], unusedImports: Vector[PythonSourceFacts.Named],
    functions: Vector[PythonSourceFacts.ModuleFunction], printCalls: Int, inputCalls: Int, sleepCalls: Int, randomUses: Int,
    passStatements: Int, endlessLoops: Int, loopDepth: Int, appendingNestedFor: Boolean, listComprehensions: Boolean, dictionariesOrSets: Boolean,
    underscoreVariables: Vector[PythonSourceFacts.Named], statementLines: Int) {
  /** The module's functions no code outside their own definition uses. */
  def unusedFunctions: Vector[PythonSourceFacts.ModuleFunction] = functions.filterNot(_.used)
}

object PythonSourceFacts {
  /** An import statement on `line` binding `names`. */
  final case class Import(line: Int, names: Vector[String])

  /** A name bound on `line`. */
  final case class Named(name: String, line: Int)

  /** A module function declared on `line` (its `def`): whether its own body returns (not that of a nested function),
    * whether it is a stub (only `pass`, `...` and comments) and whether code outside its definition uses its name.
    */
  final case class ModuleFunction(name: String, line: Int, returns: Boolean, stub: Boolean, used: Boolean)

  /** The facts of the Python text `text` (`null` reads as empty), without the module functions named in `without`, as
    * if their definitions were not written.
    */
  def of(text: String, without: Set[String] = Set.empty): PythonSourceFacts = PythonSourceFactsReading(Option(text).getOrElse(""), without)
}
