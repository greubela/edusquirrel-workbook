package it.evadid.vm.editing.text

import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.layer.*

import it.evadid.vm.naming.BeEntityName

/** Source ranges for the module code, classes and functions of a language whose modules hold module code (Python, Scala),
  * on the declarations of its syntax tree
  * ([[ProgramDeclarations]]).
  */
object PythonMethodEditing {
  val module: BeEntityName = BeEntityName.fromCodeString("__main__")

  /** The key of `owner`'s source once it is `code`: a class is stored under the name it declares. */
  def ownerAfter(owner: BeEntityName, code: String): BeEntityName =
    if owner == module then owner
    else ProgrammingStateConverter.source(code, AppLanguage.Python).declarations.topLevelClasses.headOption
      .map(clazz => BeEntityName.fromCodeString(clazz.name)).getOrElse(owner)

  /** The module's functions, or the methods of the classes in a class's source. */
  def functions(code: String, language: AppLanguage.ProgrammingLanguage, moduleScope: Boolean): Vector[FunctionDeclaration] = {
    val declarations = ProgrammingStateConverter.source(code, language).declarations
    if moduleScope then declarations.functions else declarations.topLevelClasses.flatMap(_.functions)
  }
}
