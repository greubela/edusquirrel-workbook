package it.evadid.vm.structure

import it.evadid.core.datastructures.language.AppLanguage.Java
import it.evadid.core.datastructures.uml.*
import it.evadid.vm.code.defining.{BeDependency, BeUnknownDependency}
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.pipeline.ControllerPipelines
import it.evadid.workbook.interactions.programming.state.ProgrammingStateJavaStructured

/** Java classes in the language-independent UML model, from the syntax tree ([[ControllerPipelines.javaUmlDiagram]]). */
object JavaUmlDiagram {
  /** The classes of `state`, each box keyed by the entry that stores its class. A class whose text holds no readable
    * class is a box of its text without members. A verbatim library definition (the generated `Turtle`) is a
    * read-only library box; an edited copy is the program's own class.
    */
  def apply(state: ProgrammingStateJavaStructured): UmlClassDiagram = {
    val modules = state.definedClasses.toSeq.map { (sourceKey, code) =>
      val read = diagram(code)
      if read.classes.isEmpty then UmlClassDiagram(Seq(UmlClass(sourceKey, sourceKey.universalInterpretation(), code.trim, isAbstract = false,
        Nil, Nil, UmlClassOrigin.Program)))
      else read.copy(classes = read.classes.map(_.copy(sourceKey = sourceKey)))
    }
    UmlClassDiagram(modules.flatMap(_.classes), modules.flatMap(_.relations).distinct)
  }

  /** Read-only boxes of what a program uses without defining it ([[ExternalUmlClasses]]): the classes of the
    * libraries it calls, in their Java form, and of its unknown dependency. `java.lang`'s `System` is always known,
    * so an unknown `System.out2` is an implied member of its library box.
    */
  def external(libraries: Seq[BeDependency], unknown: Option[BeUnknownDependency]): UmlClassDiagram = {
    val called = libraries.flatMap(dependency => dependency.definition(Java).orElse(javaLibraryViews.get(dependency.structureName)))
    val shown = called.distinct.flatMap(libraryClasses)
    val implied = unknown.toSeq.flatMap(dependency => dependency.rootClasses ++ dependency.memberClasses).map(_.name.spelling()).toSet
    val java = javaLibraryViews.values.toSeq.flatMap(libraryClasses).filter(value => implied(value.name))
    ExternalUmlClasses(shown ++ java, unknown)
  }

  /** Java forms of library classes that `java.lang` provides, so no definition is printed for them. */
  private val javaLibraryViews: Map[BeEntityName, String] = Map(KnownDependencies.system.structureName ->
    """public final class System {
      |    public static PrintStream out;
      |    public static PrintStream err;
      |}
      |public class PrintStream {
      |    public void print(Object value) { }
      |    public void println(Object value) { }
      |}""".stripMargin)

  private def diagram(code: String): UmlClassDiagram = ControllerPipelines.javaUmlDiagram(code).toOption.getOrElse(UmlClassDiagram(Nil))

  private def libraryClasses(code: String): Seq[UmlClass] = diagram(code).classes.map(_.copy(origin = UmlClassOrigin.Library))
}
