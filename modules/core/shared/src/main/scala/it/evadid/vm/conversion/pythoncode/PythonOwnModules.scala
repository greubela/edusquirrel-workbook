package it.evadid.vm.conversion.pythoncode

import it.evadid.vm.conversion.layer.Phase.{Adjusted, Parsed}
import it.evadid.vm.conversion.dependencies.PythonLibraryModule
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

    /** Whether loading it runs more than definitions. */
    val runs: Boolean = code.exists {
      case _: PythonFunctionDef[?] | _: PythonClassDef[?] | _: PythonAssignment[?] | _: PythonComment[?] => false
      case _ => true
    }
    private val libraries: Set[String] = PythonBindings.inScope(imports)

    val classes: Set[String] = code.collect { case owner: PythonClassDef[Parsed] => owner.name }.toSet

    /** The classes, functions and variables of the module, those its start sets included. */
    val own: Set[String] = PythonBindings.inScope(code) ++ start.flatMap(function => PythonBindings.global(function.body.statements)) - SourceNames.entryFunction

    /** The names it uses and does not define, each with those hidden at its place. */
    val free: Seq[(PythonName[Parsed], Set[String])] = PythonBindings.free(code, own ++ libraries + SourceNames.entryFunction)

    /** Where it names a module and one of its members already, as source kept as written may (`circle.draw(3)`): the
      * module's name at its place, with the member.
      */
    val qualified: Seq[(PythonName[Parsed], String)] = {
      val visible = free.map(_._1).toSet
      code.flatMap(_.subtree).collect { case PythonAttribute(_, owner: PythonName[Parsed] @unchecked, member) if visible(owner) => owner -> member }
    }

    /** The names in the parts of it that are kept as text ([[PythonKeptText]]), which it does not define. */
    val mentioned: Set[String] = PythonBindings.withHidden(code, own ++ libraries).flatMap((node, hidden) =>
      PythonKeptText.in(text, node).flatMap(PythonTokens.words).map(_.name).filterNot(hidden)).toSet

    /** The names in its type hints, which are classes'. */
    val hinted: Set[String] = code.flatMap(_.subtree).collect {
      case parameter: PythonParameter[?] => parameter.typeHint
      case assignment: PythonAssignment[?] => assignment.typeHint
      case function: PythonFunctionDef[?] => function.returnType
    }.flatten.flatMap(hint => """\w+""".r.findAllIn(hint.spelling)).toSet -- own -- libraries

    /** Whether it uses a name that the imports of its source gave it ([[PythonLibraryModule.all]] with a `*`) and its own
      * no longer do, or imports everything of a module where that is not possible, in a function.
      */
    def misses(source: Vector[PythonStatement[Parsed]], defined: String => Boolean): Boolean = {
      val imported = source.flatMap(_.subtree).flatMap {
        case statement: PythonImportFrom[?] if statement.importAll => PythonLibraryModule.of(statement.module).toSet.flatMap(_.all)
        case statement: PythonAstElement[Parsed] @unchecked => PythonBindings.imported(statement)
        case _ => Nil
      }.toSet
      (free.map(_._1.name) ++ mentioned).exists(name => imported(name) && !defined(name)) ||
        code.flatMap(_.subtree).exists { case statement: PythonImportFrom[?] => statement.importAll; case _ => false }
    }

    /** Whether it still imports a module of `stems`, names one other than `connected`, mentions one in a part kept as
      * text, or sets a name another one `defined`, which no import in the one form gives it.
      */
    def unresolved(stems: Set[String], defined: String => Boolean, connected: Set[PythonName[Parsed]]): Boolean =
      statements.exists(PythonBindings.imported(_, stems).nonEmpty) || mentioned.exists(stems) ||
        free.exists((name, _) => stems(name.name) && !defined(name.name) && !connected(name)) || PythonBindings.globalAnywhere(code).exists(name => !own(name) && defined(name))
  }

  /** The modules `written`, one for each of `source`, with the imports of what each uses from the others, where each still
    * has the names its source's imports gave it ([[File.misses]]) and one form
    * gives every module what it uses and the program runs as one: one module runs, which no other imports; no name from
    * two modules, none of a module whose name hides there, no variable of another module set, no modules that import each
    * other.
    */
  def connected(source: Vector[TextBasedProgramModule], written: Vector[TextBasedProgramModule]): Option[Vector[TextBasedProgramModule]] = {
    val stems = written.flatMap(_.id.importedAs).toSet
    val files = written.map(module => File(module.id.importedAs, module.text))
    val from: Map[String, Vector[File]] = files.flatMap(file => file.own.toVector.map(_ -> file)).groupMap(_._1)(_._2)

    // A name a module imports and sets itself was the import's first; what a `*` gives counts where it is used before.
    val sources = source.map(module => PythonProgramParser.parseModule(module.id, module.text).statements)
    val reset = sources.exists { statements =>
      val (imports, code) = statements.partition(statement => statement.isInstanceOf[PythonImport[?]] || statement.isInstanceOf[PythonImportFrom[?]])
      val set = PythonBindings.inScope(code) ++ PythonBindings.globalAnywhere(code)
      imports.exists {
        case statement: PythonImportFrom[Parsed] if statement.importAll =>
          PythonLibraryModule.of(statement.module).exists(module => PythonBindings.usedFirst(code).intersect(set).exists(module.all))
        case statement => PythonBindings.imported(statement).exists(set)
      }
    }

    /** What `file` uses of others: the classes and, at their places, the functions and variables, each with its module;
      * and the modules it names itself.
      */
    def connections(file: File): Option[(Map[String, Set[String]], Seq[(Int, String)], Set[String])] = {
      val named = file.qualified.collect { case (owner, member) if from.get(member).exists(_.exists(_.stem.contains(owner.name))) => owner }.toSet
      val used = file.free.filter((name, _) => from.contains(name.name))
      val names = used.map(_._1.name).toSet ++ (file.hinted ++ file.mentioned).filter(from.contains)
      val single = names.forall(name => from(name).size == 1 && from(name).head.stem.nonEmpty)
      lazy val (classes, members) = names.partition(name => from(name).head.classes(name))
      // A function or variable needs its module before it, which a part kept as text does not get.
      Option.when(single && !file.unresolved(stems, from.contains, named) && !members.exists(file.mentioned)) {
        (classes.groupBy(name => from(name).head.stem.get), used.collect { case (name, hidden) if members(name.name) => (name, hidden, from(name.name).head.stem.get) })
      }.filter(_._2.forall((_, hidden, stem) => !hidden(stem))).map((classes, members) =>
        (classes, members.map((name, _, stem) => name.span.start -> stem), named.map(_.name)))
    }

    val found = files.map(connections)
    val imports = files.map(_.stem).zip(found.map(_.fold(Set.empty[String])((classes, members, named) => classes.keySet ++ members.map(_._2) ++ named))).toMap
    val running = files.filter(_.runs)
    val oneRuns = running.size <= 1 && !sources.exists(_.exists(PythonBindings.imported(_, running.flatMap(_.stem).toSet).nonEmpty))
    val complete = files.zip(sources).forall((file, source) => !file.misses(source, name => from.contains(name) || stems(name)))
    Option.when(!reset && complete && oneRuns && found.forall(_.nonEmpty) && ordered(imports.collect { case (Some(stem), used) => stem -> used }))(
      written.zip(found.flatten).map { case (module, (classes, members, named)) =>
        val text = members.sortBy(-_._1).foldLeft(module.text) { case (text, (at, stem)) => text.patch(at, s"$stem.", 0) }
        val lines = (classes.keySet ++ members.map(_._2) ++ named).toVector.sorted.flatMap(stem =>
          Option.when(named(stem) || members.exists(_._2 == stem))(s"import $stem") ++ classes.get(stem).map(names => s"from $stem import ${names.toVector.sorted.mkString(", ")}"))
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
