package it.evadid.vm.parsing.source

import it.evadid.vm.pipeline.layer.*

import it.evadid.vm.pipeline.layer.Phase.Parsed

import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeDefineFunction
import it.evadid.vm.pipeline.neutral.NeutralProgram
import it.evadid.vm.conversion.pythonexpression.PythonToExpression
import it.evadid.vm.pipeline.javacode.{JavaCompilationUnit, JavaMethodDef}
import it.evadid.vm.pipeline.pythoncode.{PythonFunctionDef, PythonModule}
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression

/** Step 3 for Java ([[SourceParsing]]): the language-neutral program ([[NeutralProgram]]), the shared expression tree
  * built from it, and each declared function with its syntax node and the definition the expression tree holds for it.
  */
final case class JavaProgramParsed(syntax: JavaCompilationUnit[Parsed], neutral: NeutralProgram,
    expression: ProgrammingStateBeExpression, functions: Vector[JavaFunctionParsed], sourceOrigins: Map[SourceIdentity[BeExpression], SourceSpan],
    /** The patterns reading applied, located in the source text. */
    appliedPatterns: Vector[it.evadid.vm.pipeline.patterns.AppliedPattern])

final case class JavaFunctionParsed(declaration: FunctionDeclaration, syntax: JavaMethodDef[Parsed], definition: Option[BeDefineFunction])

/** Step 3 for Python ([[SourceParsing]]): the program, the bound definitions and each function node with its
  * definition. Lines the grammar cannot read are unparsable statements.
  */
final case class PythonProgramParsed(syntax: PythonModule[Parsed], neutral: NeutralProgram,
    program: BeProgram, details: PythonToExpression.Details, functions: Vector[PythonFunctionParsed],
    /** The patterns reading applied, located in the source text. */
    appliedPatterns: Vector[it.evadid.vm.pipeline.patterns.AppliedPattern])

final case class PythonFunctionParsed(syntax: PythonFunctionDef[Parsed], definition: Option[BeDefineFunction])
