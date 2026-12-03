package it.evadid.vm.conversion

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.javacode.JavaCompilationUnit
import it.evadid.vm.conversion.layer.{ParsedAstElement, Phase, SourceProgram}
import it.evadid.vm.conversion.pythoncode.PythonModule

/** A Java or Python program at the Parsed layer: the trees of its frontend's parse step together with the module texts
  * they were read from (nodes keep only spans). Each case keeps its language's node family, so no caller downcasts.
  */
enum ParsedProgram {
  case Java(read: SourceProgram[JavaCompilationUnit[Phase.Parsed]])
  case Python(read: SourceProgram[PythonModule[Phase.Parsed]])

  def language: ProgrammingLanguage = this match {
    case Java(_) => AppLanguage.Java
    case Python(_) => AppLanguage.Python
  }

  /** The trees in the view every language shares. */
  def source: SourceProgram[ParsedAstElement] = this match {
    case Java(read) => read
    case Python(read) => read
  }
}
