package it.evadid.vm.parsing.source

import it.evadid.vm.pipeline.pythoncode.{PythonClassDef, PythonFunctionDef, PythonFunctionOutline, PythonModule, PythonStatement, PythonUnsupportedStatement}

/** The declarations of a Python text that the structure editors work with, read from its syntax tree
  * ([[PythonSource.syntax]]): the module's classes with their methods, and its functions. Unsupported function
  * definitions (`*args`, decorators with arguments) count through their outline ([[PythonFunctionOutline]]); lines the
  * grammar cannot read declare nothing. Spans cover whole lines: from the start of the first line (a decorator's) to
  * the end of the last one, its line break included.
  */
final case class PythonDeclarations(classes: Vector[PythonClassDeclaration], functions: Vector[PythonFunctionDeclaration])

final case class PythonClassDeclaration(name: String, span: SourceSpan, functions: Vector[PythonFunctionDeclaration])

/** A function or method (`owner` names its class): decorators as written (`@staticmethod`), parameters as written
  * (`count: int = 3`, named `count`), its return hint and `code`, its text without its indentation.
  */
final case class PythonFunctionDeclaration(name: String, owner: Option[String], decorators: Vector[String],
    parameters: Vector[PythonFunctionOutline.Parameter], returnType: Option[String], span: SourceSpan, code: String)

object PythonDeclarations {
  def apply(source: String, syntax: PythonModule): PythonDeclarations = {
    val lines = SourceLines(source)
    def wholeLines(span: SourceSpan): SourceSpan = {
      val lineBreak = source.indexOf('\n', span.end)
      lines.span(SourceText.indentationStart(source, span.start), if lineBreak < 0 then source.length else lineBreak + 1)
    }
    def function(owner: Option[String], name: String, decorators: Vector[String], parameters: Vector[PythonFunctionOutline.Parameter],
        returnType: Option[String], span: SourceSpan) = {
      val whole = wholeLines(span)
      PythonFunctionDeclaration(name, owner, decorators.map("@" + _), parameters, returnType, whole, SourceText.dedent(whole.text(source)))
    }
    def functionsIn(statements: Vector[PythonStatement], owner: Option[String]): Vector[PythonFunctionDeclaration] = statements.collect {
      case definition: PythonFunctionDef => function(owner, definition.name, definition.decorators, definition.parameters.map(parameter =>
        PythonFunctionOutline.Parameter(parameter.name, parameter.span.text(source))), definition.returnType.map(_.spelling), definition.span)
      case PythonUnsupportedStatement(span, _, Some(outline)) =>
        function(owner, outline.name, outline.decorators, outline.parameters, outline.returnType, span)
    }
    PythonDeclarations(syntax.statements.collect { case owner: PythonClassDef =>
      PythonClassDeclaration(owner.name, wholeLines(owner.span), functionsIn(owner.members, Some(owner.name)))
    }, functionsIn(syntax.statements, None))
  }
}
