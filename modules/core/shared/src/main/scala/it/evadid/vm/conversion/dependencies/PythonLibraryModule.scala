package it.evadid.vm.conversion.dependencies

import it.evadid.core.datastructures.language.AppLanguage.Python
import it.evadid.vm.code.defining.LibraryFile
import it.evadid.vm.conversion.intrinsics.SharedOperations

/** What a library's Python file offers a program that imports it: a module of functions and values, which programs
  * write with its name (`math.sqrt`), or one of classes, which they write by their own names (`Robot`).
  *
  * @param names   the functions and values, with the further names Python reads for the module's operations (`turtle.fd`)
  * @param classes the classes, in the file's order
  */
private[conversion] final case class PythonLibraryModule(file: LibraryFile, names: Set[String], classes: Vector[String]) {
  /** The statement a program imports it by in the form Eva writes. */
  def importLine: String = if classes.isEmpty then s"import ${file.name}" else s"from ${file.name} import ${classes.mkString(", ")}"

  /** How a program writes the module's `name`. */
  def written(name: String): Seq[String] = if classes.contains(name) then Seq(name) else Seq(file.name, name)

  /** What `from module import *` gives a program. */
  def offered: Set[String] = names ++ classes
}

private[conversion] object PythonLibraryModule {
  /** The modules of the known libraries a program has to import, in registry order. */
  lazy val all: Vector[PythonLibraryModule] = {
    val read = SharedOperations.paths(Python).collect { case Seq(module, name) => module -> name }.groupMap(_._1)(_._2)
    KnownDependencies.all.toVector.flatMap(_.filesIn(Python)).filterNot(_.origin == LibraryFile.Origin.Always).map { file =>
      val declared = LibraryDeclarations(file.text)
      PythonLibraryModule(file, declared.names ++ read.getOrElse(file.name, Set.empty), declared.classes)
    }
  }

  private lazy val byName: Map[String, PythonLibraryModule] = all.map(module => module.file.name -> module).toMap

  def of(module: String): Option[PythonLibraryModule] = byName.get(module)

  /** The modules a program can have `name` from: the one of that name, or those offering it. */
  def offering(name: String): Vector[PythonLibraryModule] = of(name).fold(all.filter(_.offered(name)))(Vector(_))
}
