package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.conversion.layer.Phase.{Adjusted, Parsed}
import it.evadid.vm.conversion.layer.Program
import it.evadid.vm.conversion.project.{ModuleId, TextBasedProgramModule}
import it.evadid.vm.naming.SourceNames

/** The imports between a program's own Python modules. Reading leaves them out, as the modules are one program
  * ([[PythonToNeutral]]); each module written by itself gets them back ([[connected]]) in the form of a library's
  * ([[it.evadid.vm.conversion.dependencies.PythonLibraryModule.written]]): a class by its name after
  * `from circle import Circle`, a function or variable through its module after `import circle`.
  */
private[conversion] object PythonOwnModules {
  /** `program` with what it takes from its own modules (`stems`) through their names as one program has it: after
    * `import circle`, `circle.draw` is `draw`. A module's name that the program binds itself or whose variables it sets
    * stays, and so does a name it also defines.
    */
  def unqualified(program: Program[PythonModule[Adjusted]], stems: Set[String]): Program[PythonModule[Adjusted]] = program.map { module =>
    val bound = PythonBindings.anywhere(module)
    val set = module.subtree.collect { case assignment: PythonAssignment[Adjusted] @unchecked => assignment.target }
      .collect { case PythonAttribute(_, PythonName(_, owner), _) => owner }.toSet
    val imported = module.subtree.collect { case PythonImport(_, name, None, Vector()) if stems(name) && !bound(name) && !set(name) => name }.toSet
    if imported.isEmpty then module
    else PythonAstRewrite[Adjusted, PythonModule[Adjusted]](module) {
      case PythonAttribute(origin, PythonName(_, owner), name) if imported(owner) && !bound(name) => PythonName(origin, name)
    }
  }

  /** A written module: its name for the others, its text and what it defines for them. */
  private final case class File(stem: Option[String], text: String) {
    private val statements: Vector[PythonStatement[Parsed]] =
      PythonProgramParser.parseModule(ModuleId.forKind(PythonFrontend.kind), text).statements
    private val (imports, code) = statements.partition(statement => statement.isInstanceOf[PythonImport[?]] || statement.isInstanceOf[PythonImportFrom[?]])
    private val start = code.collect { case function: PythonFunctionDef[Parsed] if function.name == SourceNames.entryFunction => function }
    private val libraries: Set[String] = PythonBindings.inScope(imports)

    val classes: Set[String] = code.collect { case owner: PythonClassDef[Parsed] => owner.name }.toSet

    /** The classes, functions and variables of the module, those its start sets included. */
    val own: Set[String] = PythonBindings.inScope(code) ++ start.flatMap(function => PythonBindings.global(function.body.statements)) - SourceNames.entryFunction

    /** The names it uses and does not define, each with those hidden at its place. */
    val free: Seq[(PythonName[Parsed], Set[String])] = PythonBindings.free(code, own ++ libraries + SourceNames.entryFunction)

    /** The names in its type hints, which are classes'. */
    val hinted: Set[String] = code.flatMap(_.subtree).collect {
      case parameter: PythonParameter[?] => parameter.typeHint
      case assignment: PythonAssignment[?] => assignment.typeHint
      case function: PythonFunctionDef[?] => function.returnType
    }.flatten.flatMap(hint => """\w+""".r.findAllIn(hint.spelling)).toSet -- own -- libraries

    /** Whether it still imports or names a module of `stems` or sets a name another one `defined`, which no import in
      * the one form gives it.
      */
    def unresolved(stems: Set[String], defined: String => Boolean): Boolean =
      statements.exists(PythonBindings.imported(_, stems).nonEmpty) ||
        free.exists((name, _) => stems(name.name) && !defined(name.name)) || PythonBindings.globalAnywhere(code).exists(name => !own(name) && defined(name))
  }

  /** The modules `written`, one for each of `source`, with the imports of what each uses from the others, where one form
    * gives every module what it uses: no name from two modules, none of a module whose name hides there, no variable of
    * another module set, no modules that import each other.
    */
  def connected(source: Vector[TextBasedProgramModule], written: Vector[TextBasedProgramModule]): Option[Vector[TextBasedProgramModule]] = {
    val stems = written.flatMap(_.id.importedAs).toSet
    val files = written.map(module => File(module.id.importedAs, module.text))
    val from: Map[String, Vector[File]] = files.flatMap(file => file.own.toVector.map(_ -> file)).groupMap(_._1)(_._2)

    // A name a module imports from another and sets itself was the other's first.
    val reset = source.exists { module =>
      val (imports, code) = PythonProgramParser.parseModule(module.id, module.text).statements.partition(_.isInstanceOf[PythonImportFrom[?]])
      val set = PythonBindings.inScope(code) ++ PythonBindings.globalAnywhere(code)
      imports.exists(PythonBindings.imported(_, stems).exists(set))
    }

    /** What `file` uses of others: the classes and, at their places, the functions and variables, each with its module. */
    def connections(file: File): Option[(Map[String, Set[String]], Seq[(Int, String)])] = {
      val used = file.free.filter((name, _) => from.contains(name.name))
      val names = used.map(_._1.name).toSet ++ file.hinted.filter(from.contains)
      val single = names.forall(name => from(name).size == 1 && from(name).head.stem.nonEmpty)
      Option.when(single && !file.unresolved(stems, from.contains)) {
        val (classes, members) = names.partition(name => from(name).head.classes(name))
        (classes.groupBy(name => from(name).head.stem.get), used.collect { case (name, hidden) if members(name.name) => (name, hidden, from(name.name).head.stem.get) })
      }.filter(_._2.forall((_, hidden, stem) => !hidden(stem))).map((classes, members) => classes -> members.map((name, _, stem) => name.span.start -> stem))
    }

    val found = files.map(connections)
    val imports = files.map(_.stem).zip(found.map(_.fold(Set.empty[String])((classes, members) => classes.keySet ++ members.map(_._2)))).toMap
    Option.when(!reset && found.forall(_.nonEmpty) && ordered(imports.collect { case (Some(stem), used) => stem -> used }))(
      written.zip(found.flatten).map { case (module, (classes, members)) =>
        val text = members.sortBy(-_._1).foldLeft(module.text) { case (text, (at, stem)) => text.patch(at, s"$stem.", 0) }
        val lines = (classes.keySet ++ members.map(_._2)).toVector.sorted.flatMap(stem =>
          Option.when(members.exists(_._2 == stem))(s"import $stem") ++ classes.get(stem).map(names => s"from $stem import ${names.toVector.sorted.mkString(", ")}"))
        val (before, rest) = PythonModuleText.splitImports(text)
        if lines.isEmpty then module else module.copy(text = (before.toVector ++ lines).mkString("\n") + "\n\n" + rest)
      })
  }

  /** Whether modules that import what `imports` says can be loaded one after the other. */
  @annotation.tailrec
  private def ordered(imports: Map[String, Set[String]]): Boolean = {
    val (ready, waiting) = imports.partition(_._2.forall(!imports.contains(_)))
    waiting.isEmpty || (ready.nonEmpty && ordered(waiting))
  }
}
