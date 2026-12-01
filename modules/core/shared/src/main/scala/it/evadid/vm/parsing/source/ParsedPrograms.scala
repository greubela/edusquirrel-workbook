package it.evadid.vm.parsing.source

import it.evadid.vm.BeProgram
import it.evadid.vm.code.abstractions.BeExpression
import it.evadid.vm.code.defining.BeDefineFunction
import it.evadid.vm.pipeline.neutral.NeutralProgram
import it.evadid.vm.conversion.pythonexpression.PythonToExpression
import it.evadid.vm.pipeline.javacode.{JavaCompilationUnit, JavaMethodDef}
import it.evadid.vm.pipeline.pythoncode.PythonModule
import it.evadid.workbook.interactions.programming.state.ProgrammingStateBeExpression

/** Step 3 for Java ([[SourceParsing]]): the language-neutral program ([[NeutralProgram]]), the shared expression tree
  * built from it, and each structured function with its syntax node and the definition the expression tree holds for it.
  */
final case class JavaProgramParsed(structured: JavaSourceStructured, syntax: JavaCompilationUnit, neutral: NeutralProgram,
    expression: ProgrammingStateBeExpression, functions: Vector[JavaFunctionParsed], sourceOrigins: Map[SourceIdentity[BeExpression], SourceSpan],
    /** The patterns reading applied, located in the source text. */
    appliedPatterns: Vector[it.evadid.vm.pipeline.ControllerPipelines.AppliedPattern])

final case class JavaFunctionParsed(structured: JavaFunctionStructured, syntax: JavaMethodDef, definition: Option[BeDefineFunction])

/** Step 3 for Python ([[SourceParsing]]): the program, the bound definitions and each structured function with its
  * definition. Lines the grammar cannot read are unparsable statements.
  */
final case class PythonProgramParsed(structured: PythonSourceStructured, syntax: PythonModule, neutral: NeutralProgram,
    program: BeProgram, details: PythonToExpression.Details, functions: Vector[PythonFunctionParsed],
    /** The patterns reading applied, located in the source text. */
    appliedPatterns: Vector[it.evadid.vm.pipeline.ControllerPipelines.AppliedPattern])

final case class PythonFunctionParsed(structured: PythonFunctionStructured, definition: Option[BeDefineFunction])
