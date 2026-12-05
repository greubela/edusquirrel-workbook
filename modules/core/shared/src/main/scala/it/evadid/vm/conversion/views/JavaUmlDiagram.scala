package it.evadid.vm.conversion.views

import it.evadid.core.datastructures.uml.*
import it.evadid.vm.conversion.Pipelines
import it.evadid.workbook.interactions.programming.state.ProgrammingStateTextBased

/** Java classes in the language-independent UML model, from the syntax tree ([[Pipelines.java.umlDiagram]]). */
private[conversion] object JavaUmlDiagram {
  /** The classes of all modules of `state`, each box keyed by the entry that stores its class and naming its module (a
    * class several modules define, by the first). A class whose text holds no readable class (a module's loose code,
    * `Main`) is a box of its text without members. A verbatim library definition (the generated `Turtle`) is a
    * read-only library box; an edited copy is the program's own class.
    */
  def apply(state: ProgrammingStateTextBased): UmlClassDiagram = {
    val modules = state.singleModules.flatMap(single => single.definedClasses.toSeq.map((key, code) => (key, code, single.modules.head.id)))
      .distinctBy(_._1).map { (sourceKey, code, id) =>
        val read = diagram(code)
        if read.classes.isEmpty then UmlClassDiagram(Seq(UmlClass(sourceKey, sourceKey.universalInterpretation(), code.trim, isAbstract = false,
          Nil, Nil, UmlClassOrigin.Program, module = Some(id))))
        else read.copy(classes = read.classes.map(_.copy(sourceKey = sourceKey, module = Some(id))))
      }
    UmlClassDiagram(modules.flatMap(_.classes), modules.flatMap(_.relations).distinct)
  }

  private def diagram(code: String): UmlClassDiagram = Pipelines.java.umlDiagram(code).toOption.getOrElse(UmlClassDiagram(Nil))

}
