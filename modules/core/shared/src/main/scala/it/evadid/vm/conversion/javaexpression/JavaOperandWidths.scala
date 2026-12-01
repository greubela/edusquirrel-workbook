package it.evadid.vm.conversion.javaexpression

import it.evadid.vm.parsing.java.clean.model.JavaAST.*
import it.evadid.vm.parsing.java.clean.model.JavaAST
import it.evadid.vm.parsing.java.clean.model.JavaType.*
import it.evadid.vm.parsing.source.{JavaFunctionStructured, JavaSyntax, SourceSpan}

/** How wide a Java number is, as far as the source shows: Java's division and remainder truncate only `int`s alike in
  * every language ([[JavaToExpression]] reads them as `int(a / b)` and `int(math.fmod(a, b))`), so the reader asks
  * this before it reads one. `fieldTypes` are the program's field types as written, by class and field name.
  */
private[javaexpression] final class JavaOperandWidths(syntax: JavaSyntax, origin: JavaAST => Option[SourceSpan],
    fieldTypes: Map[(String, String), String]) {
  import JavaOperandWidths.Width
  import Width.*

  /** The width of `value`, read with `locals` in the class or module `owner`. */
  def of(value: JavaExpression, locals: Map[String, JavaVariableDeclaration], owner: Option[String]): Width = value match {
    case JavaLiteral(raw, JAVA_INTEGER) => if raw.toIntOption.isDefined then Int32 else PossiblyWidened
    case JavaLiteral(_, JAVA_FLOAT) | JavaCastExpression(JAVA_FLOAT, _) => Floating
    case JavaCastExpression(JAVA_INTEGER, _) => PossiblyWidened
    case JavaParenthesizedExpression(inner) => of(inner, locals, owner)
    case JavaOperationUnary("+" | "-", inner) => of(inner, locals, owner)
    case field: JavaAttributeAccess => JavaPaths.of(field).map(path => of(JavaTarget(path.last, path.dropRight(1)), locals, owner)).getOrElse(Unknown)
    case JavaTarget(name, path, None) =>
      val receiver = path match {
        case Seq() | Seq("this") => owner
        case Seq(value) => Some(locals.get(value).fold(value)(_.javaType.typenameInCode))
        case _ => None
      }
      val local = if path.isEmpty then locals.get(name).map(declared) else None
      local.orElse(receiver.flatMap(cls => fieldTypes.get(cls -> name)).map(named)).getOrElse(Unknown)
    case JavaFunctionCall(target, values) => returned(target.locationString :+ target.name, values, locals, owner)
    case JavaCallExpression(callee, values) => JavaPaths.of(callee).map(returned(_, values, locals, owner)).getOrElse(Unknown)
    case JavaOperationBinary(left, "+" | "-" | "*" | "/" | "%", right) => promoted(Seq(of(left, locals, owner), of(right, locals, owner)))
    case _ => Unknown
  }

  private def named(name: String): Width = name match {
    case "byte" | "short" | "int" => Int32
    case "long" => PossiblyWidened
    case "double" | "float" => Floating
    case _ => Unknown
  }

  private def declared(variable: JavaVariableDeclaration): Width = variable.javaType match {
    case JAVA_FLOAT => Floating
    case JAVA_INTEGER =>
      // The grammar groups all integer widths. The declaration span still distinguishes long.
      val header = origin(variable).map(span => syntax.structured.codeMasked.substring(span.start, span.end).takeWhile(_ != '='))
      if header.exists("\\b(?:byte|short|int)\\b".r.findFirstIn(_).isDefined) then Int32 else PossiblyWidened
    case _ => Unknown
  }

  /** The kind of an arithmetic result. `int` arithmetic stays `int`: its overflow is a known difference to Python's
    * unbounded integers (ConversionInfo), as everywhere else.
    */
  private def promoted(kinds: Seq[Width]): Width =
    if kinds.contains(Floating) then Floating
    else if kinds.isEmpty || kinds.contains(Unknown) then Unknown
    else if kinds.forall(_ == Int32) then Int32
    else PossiblyWidened

  private lazy val programMethods = syntax.structured.programClasses.flatMap(_.functions) ++
    syntax.structured.looseMembers.collect { case method: JavaFunctionStructured => method }

  private def returned(path: Seq[String], values: Seq[JavaExpression], locals: Map[String, JavaVariableDeclaration], owner: Option[String]): Width = {
    val receiverClass = path.dropRight(1) match {
      case Seq() | Seq("this") => owner
      case Seq(receiver) => Some(locals.get(receiver).fold(receiver)(_.javaType.typenameInCode))
      case _ => None
    }
    val returns = programMethods.filter(method => method.name == path.last && method.parameters.size == values.size &&
      (receiverClass.contains(method.className) || (path.size == 1 && method.className.isEmpty))).flatMap(_.returnType).map(named).distinct
    if returns.nonEmpty then returns match {
      case Seq(only) => only
      case _ => Unknown
    } else path.mkString(".").stripPrefix("java.lang.") match {
      case "Math.sqrt" | "Math.pow" | "Math.floor" | "Math.random" | "Double.parseDouble" => Floating
      case "Integer.parseInt" => Int32
      case "Math.round" => PossiblyWidened
      case "Math.abs" | "Math.max" | "Math.min" => promoted(values.map(of(_, locals, owner)))
      case _ => Unknown
    }
  }
}

private[javaexpression] object JavaOperandWidths {
  /** `int` or narrower; `long` or unknown integer width; `double` or `float`; not known. */
  enum Width { case Int32, PossiblyWidened, Floating, Unknown }
}
