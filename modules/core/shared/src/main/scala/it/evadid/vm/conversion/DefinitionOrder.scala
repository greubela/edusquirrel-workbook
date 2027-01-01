package it.evadid.vm.conversion

/** The one order of a Python module's top-level statements, used where module code is joined to classes
  * ([[it.evadid.vm.editing.text.ProgramOwners]]) and where it is written ([[printing.ModuleLayout]]): imports lead, then
  * the definitions as one block in source order, then the script statements in order. Definitions are imports, `def`,
  * `class` and assignments whose value calls nothing; everything else is a script statement.
  *
  * One linear pass in source order, without a dependency graph: a definition joins the block unless its
  * definition-time names (bases, decorators, class-level values and annotations, default values; not bodies) or the
  * names it binds meet a name a script statement before it bound or read, it binds a name again after a script
  * statement, or after a script statement its definition-time code calls a name the module binds (that function may
  * read what the script statement bound). Such a definition stays in place, and its names join the script's.
  */
private[vm] object DefinitionOrder {
  enum Kind {
    case Import, Definition, Script
  }

  /** A top-level statement: `needs` are its definition-time names (a script statement's: every name it uses), `binds`
    * the names it binds, `calls` the names its definition-time code calls; `opaque` when its definition-time code
    * cannot be read (a decorator's arguments), so it moves only above no script statement.
    */
  final case class Statement[A](value: A, kind: Kind, needs: Set[String], binds: Set[String], calls: Set[String] = Set.empty,
      opaque: Boolean = false)

  /** The statements in order: the imports, the definitions block and the rest (script statements and the definitions
    * that stay with them).
    */
  final case class Ordered[A](imports: Vector[A], definitions: Vector[A], rest: Vector[A]) {
    def all: Vector[A] = imports ++ definitions ++ rest
  }

  /** The statements a run of the module's definitions alone leaves out: the script statements, and each definition whose
    * definition-time names only left-out statements bind (`doubled = n * 2` after `n = int(input())`). Every other
    * definition stays, in source order, so the last one of a name counts.
    */
  def leftOut[A](statements: Seq[Statement[A]]): Vector[A] =
    statements.foldLeft((Vector.empty[A], Set.empty[String], Set.empty[String])) { case ((out, bound, missing), statement) =>
      if statement.kind == Kind.Script || statement.needs.exists(missing) then (out :+ statement.value, bound, missing ++ (statement.binds -- bound))
      else (out, bound ++ statement.binds, missing -- statement.binds)
    }._1

  def of[A](statements: Seq[Statement[A]]): Ordered[A] = {
    final case class Pass(ordered: Ordered[A] = Ordered[A](Vector.empty, Vector.empty, Vector.empty),
        script: Set[String] = Set.empty, bound: Set[String] = Set.empty, imported: Set[String] = Set.empty) {
      def staying(statement: Statement[A]): Pass = copy(ordered = ordered.copy(rest = ordered.rest :+ statement.value),
        script = script ++ statement.needs ++ statement.binds, bound = bound ++ statement.binds)
    }
    statements.foldLeft(Pass()) { (pass, statement) =>
      val afterScript = pass.ordered.rest.nonEmpty
      val moves = statement.kind != Kind.Script && (statement.needs ++ statement.binds).intersect(pass.script).isEmpty &&
        !(afterScript && (statement.opaque || statement.binds.exists(pass.bound) || statement.calls.exists(name => pass.bound(name) && !pass.imported(name))))
      if !moves then pass.staying(statement)
      else if statement.kind == Kind.Import then pass.copy(ordered = pass.ordered.copy(imports = pass.ordered.imports :+ statement.value),
        bound = pass.bound ++ statement.binds, imported = pass.imported ++ statement.binds)
      else pass.copy(ordered = pass.ordered.copy(definitions = pass.ordered.definitions :+ statement.value), bound = pass.bound ++ statement.binds)
    }.ordered
  }
}
