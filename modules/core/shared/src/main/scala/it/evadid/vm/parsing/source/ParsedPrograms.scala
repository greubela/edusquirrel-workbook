package it.evadid.vm.parsing.source

import it.evadid.vm.conversion.layer.*

import it.evadid.vm.conversion.layer.Phase.Parsed

import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeDefineFunction
import it.evadid.vm.conversion.javacode.{JavaCompilationUnit, JavaMethodDef}
import it.evadid.vm.conversion.pythoncode.{PythonFunctionDef, PythonModule}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression

/** Step 3 for Java ([[SourceParsing]]): the shared expression tree read through the conversion API, and each declared
  * function with its syntax node and the definition the expression tree holds for it.
  */
final case class JavaProgramParsed(syntax: JavaCompilationUnit[Parsed],
    expression: ProgrammingStateBeExpression, functions: Vector[JavaFunctionParsed], sourceOrigins: Map[SourceIdentity[BeExpression], SourceSpan],
    /** The patterns reading applied, located in the source text. */
    appliedPatterns: Vector[it.evadid.vm.conversion.layer.AppliedPattern])

final case class JavaFunctionParsed(declaration: FunctionDeclaration, syntax: JavaMethodDef[Parsed], definition: Option[BeDefineFunction])

/** Step 3 for Python ([[SourceParsing]]): the program read through the conversion API, each function node with its
  * definition, and where the bound parts come from. Lines the grammar cannot read are unparsable statements.
  */
final case class PythonProgramParsed(syntax: PythonModule[Parsed],
    program: BeProgram, functions: Vector[PythonFunctionParsed], sourceOrigins: Map[SourceIdentity[BeExpression], SourceSpan],
    /** The patterns reading applied, located in the source text. */
    appliedPatterns: Vector[it.evadid.vm.conversion.layer.AppliedPattern])

final case class PythonFunctionParsed(syntax: PythonFunctionDef[Parsed], definition: Option[BeDefineFunction])
