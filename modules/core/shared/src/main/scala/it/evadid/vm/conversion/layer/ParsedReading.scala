package it.evadid.vm.conversion.layer

import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.{DefinitionOrder, FlowStatement}
import it.evadid.vm.conversion.project.TextBasedProgramModule

/** The role of a top-level statement of a text as written, which views, splitting and starts tell apart. */
enum StatementRole {
  /** Java's `package` declaration. */
  case Package
  /** An import or include, and Arduino C's preprocessor directives. */
  case Import
  case Comment
  case Other
}

/** What a text language answers about its texts read as written, from the trees of its node family `N` (a module's
  * root: a Java compilation unit, a Python module, an Arduino sketch) at the Parsed layer: each language answers in its own package, its frontend
  * names it ([[TextFrontend.trees]]), and [[it.evadid.vm.conversion.ParsedProgram]] and the views reading it ask it
  * instead of matching on the language.
  */
private[conversion] trait ParsedReading[N[_] <: ParsedAstElement] {
  /** A module read alone exactly as written, verbatim library code included (which the frontend's parse step blanks
    * where the language masks it); none where its grammar fails.
    */
  def verbatim(module: TextBasedProgramModule): Option[SourceProgram[N[Phase.Parsed]]]

  /** How the language's text writes comments and strings. */
  def textStyle: TextStyle

  /** A module's top-level statements, comments included, in source order. */
  def topLevel(root: N[Phase.Parsed]): Vector[ParsedAstElement]

  /** The role of one of [[topLevel]]'s statements. */
  def role(statement: ParsedAstElement): StatementRole

  /** The statements of a block (a body), comments included, if `node` is one. */
  def blockStatements(node: ParsedAstElement): Option[Vector[ParsedAstElement]]

  /** The dotted path `node` uses, if it uses one: a call's callee (with its span), an assignment's target or an attribute
    * read, with the parts to search for further uses ([[it.evadid.vm.conversion.SourceUses]]).
    */
  def use(node: GenericAstElement): Option[(Seq[String], SourceSpan, Seq[GenericAstElement])]

  /** The names the top level of a program imports from a module to write them alone, each with its dotted path there
    * (Python's `from math import sqrt`: `sqrt` and `math.sqrt`); none for a language whose code names members by their
    * class.
    */
  def importedNames(read: SourceProgram[N[Phase.Parsed]]): Map[String, Seq[String]] = Map.empty

  /** The top-level classes as written, by name and span in their module's text, in source order: what the structure
    * editors split a text into ([[it.evadid.vm.editing.text.ProgramOwners]]).
    */
  def classes(read: SourceProgram[N[Phase.Parsed]]): Vector[(String, SourceSpan)]

  /** Whether what a module defines depends on where it is defined ([[DefinitionOrder]]): Python's module code runs a
    * definition where it stands.
    */
  def ordersDefinitions: Boolean

  /** The top-level statements as [[DefinitionOrder]] reads them, in source order; none for a language that does not
    * order its definitions ([[ordersDefinitions]]), or a module with a line the grammar cannot read.
    */
  def definitionStatements(read: SourceProgram[N[Phase.Parsed]]): Option[Vector[DefinitionOrder.Statement[SourceSpan]]]

  /** The functions a program starts, each with whether the program's code calls it, in the order a run tries them;
    * `normalized` is the read program's Normalized layer (kept per text), for a language that finds its start there.
    */
  def starts(read: SourceProgram[N[Phase.Parsed]], normalized: => PipelineResult[SourceProgram[N[Phase.Normalized]]])
  : PipelineResult[Vector[(ParsedAstElement, Boolean)]]

  /** Where the definition of `function` starts in `text` when it begins before its node (a Java method's modifiers,
    * a Python function's decorators); none where its node starts it.
    */
  def signatureStart(function: ParsedAstElement, text: String): Option[Int]

  /** The text a program typed as `typed` is read from: as typed, or completed where the language reads the typed text
    * otherwise (Python's empty bodies).
    */
  def prepared(typed: String): String

  /** `text`, read as `read`, without the library classes it holds (a downloaded Java project's `Turtle`, a downloaded
    * Python file's `Robot`), and those libraries; none for a language whose texts hold no library classes.
    */
  def withoutLibraryClasses(text: String, read: SourceProgram[N[Phase.Parsed]]): Option[(String, Set[BeDependency])]

  /** Where the text declares a local again while one of that name is in scope, where the language does not allow it. */
  def redeclaredLocals(read: SourceProgram[N[Phase.Parsed]]): Vector[(String, SourceSpan)]

  /** A text's statements as a flowchart's, where the language reads them so ([[it.evadid.vm.conversion.ControlFlow]]). */
  def controlFlow(source: String, dependencies: Set[BeDependency]): Option[List[FlowStatement]]
}
