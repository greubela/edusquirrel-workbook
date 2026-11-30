package it.evadid.vm.editing

import it.evadid.vm.parsing.generic.abstractions.GenericAST
import it.evadid.vm.parsing.java.clean.JavaSourceMap
import it.evadid.vm.parsing.java.clean.model.JavaAST
import it.evadid.vm.parsing.java.clean.model.JavaAST.{JavaClassDef, JavaLambdaExpression, JavaMethodDef, JavaVariableDeclaration}
import it.evadid.vm.parsing.python.clean.model.PyAST
import it.evadid.vm.parsing.python.clean.model.PyAST.{PyAugAssignment, PyClassDef, PyForStatement, PyFunctionDef, PySimpleAssignment, PyTarget,
  PyUnparsableStatement}
import it.evadid.vm.parsing.source.{PythonSyntax, SourceParsing, SourceTokens}
import it.evadid.vm.parsing.source.SourceParsing.SourceLanguage

/** Renames a class in Java or Python source, using what the parsers know about it rather than its spelling.
  *
  * The lexer's tokens ([[SourceTokens]]) leave out comments and strings and give each word its neighbours; the
  * syntax tree gives the scopes and the names they bind. A word spelled like the class is renamed where it can
  * only be the class (its declaration, Java type positions, `new`, constructors, Python annotations and bases), is
  * kept where it is something else (a member after `.`, a declared variable, parameter, method or function, a
  * keyword argument), and elsewhere is renamed unless a variable, parameter or field of that name is visible
  * there. A source with unreadable parts cannot be analysed and is not renamed (`None`).
  */
object ClassRenaming {

  /** A token that matters for the context of a word: words, symbols, brackets and string literals. */
  private final case class Lexeme(start: Int, end: Int, text: String, word: Boolean, parameter: Boolean = false) {
    def is(value: String): Boolean = text == value
  }

  /** Names bound within the characters `[start, end)`. */
  private final case class Scope(start: Int, end: Int, names: Set[String]) {
    def binds(offset: Int, name: String): Boolean = start <= offset && offset < end && names(name)
  }

  /** The lexemes of a source in order; Python keeps line ends, and words directly in a `def`'s parentheses are
    * marked as parameters.
    */
  private def lexemes(tokens: Seq[SourceTokens.Token], python: Boolean): Vector[Lexeme] = {
    def flatten(values: Seq[SourceTokens.Token], parameters: Boolean): Vector[Lexeme] =
      values.foldLeft(Vector.empty[Lexeme]) { (done, token) => token match {
        case SourceTokens.Word(start, end, text) => done :+ Lexeme(start, end, text, word = true, parameter = parameters)
        case symbol: SourceTokens.Symbol if python && symbol.text == "\n" => done :+ Lexeme(symbol.start, symbol.end, "\n", word = false)
        case symbol: SourceTokens.Symbol if symbol.isSpace => done
        case SourceTokens.Symbol(start, end, text) => done :+ Lexeme(start, end, text, word = false)
        case SourceTokens.Opaque(start, end, comment, _) => if comment then done else done :+ Lexeme(start, end, "\"", word = false)
        case SourceTokens.Group(open, start, end, children, closed) =>
          val defining = python && open == '(' && done.takeRight(2).map(_.text).headOption.contains("def")
          val close = Map('(' -> ")", '[' -> "]", '{' -> "}")(open)
          (done :+ Lexeme(start, start + 1, open.toString, word = false)) ++ flatten(children, defining) ++
            Option.when(closed)(Lexeme(end - 1, end, close, word = false))
      }}
    flatten(tokens, parameters = false)
  }

  private def renamed(code: String, words: Seq[Lexeme], to: String): String =
    words.sortBy(_.start).foldRight(code)((word, text) => text.substring(0, word.start) + to + text.substring(word.end))

  /** A word spelled like the class with its neighbours. */
  private final case class Occurrence(all: Vector[Lexeme], index: Int) {
    def word: Lexeme = all(index)
    def at(offset: Int): Option[Lexeme] = all.lift(index + offset)
    def before: Option[String] = at(-1).map(_.text)
    /** The lexeme after the bracket group that opens right after the word. */
    def afterGroup: Option[Lexeme] = {
      val closing = all.indices.drop(index + 1).scanLeft((index, 0)) { case ((_, depth), position) =>
        position -> (depth + (if all(position).is("(") then 1 else if all(position).is(")") then -1 else 0))
      }.drop(1).find(_._2 == 0).map(_._1)
      closing.flatMap(position => all.lift(position + 1))
    }
  }

  /** The occurrences of `from` that `isClass` accepts. */
  private def occurrences(all: Vector[Lexeme], from: String)(isClass: Occurrence => Boolean): Seq[Lexeme] =
    all.indices.filter(index => all(index).word && all(index).is(from)).map(Occurrence(all, _)).filter(isClass).map(_.word)

  // Java

  /** Words that precede a type, and words that are no type although they precede a name or value. */
  private val javaTypeContext = Set("new", "class", "interface", "enum", "record", "extends", "implements", "instanceof", "throws")
  private val javaKeywords = Set("return", "throw", "new", "case", "else", "yield", "assert", "do", "try", "finally", "this", "super",
    "public", "private", "protected", "static", "final", "abstract", "default", "synchronized", "import", "package", "goto", "const")

  private def javaScopes(node: JavaSourceMap.Node[JavaAST]): Vector[Scope] = {
    def declared(value: GenericAST): Seq[String] = value match {
      case _: JavaClassDef => Nil
      case declaration: JavaVariableDeclaration => declaration.name +: declaration.getChildren().flatMap(declared)
      case other => other.getChildren().flatMap(declared)
    }
    val range = node.range
    val own = node.value match {
      case method: JavaMethodDef => Vector(Scope(range.start, range.end, (method.parameters.map(_.name) ++ declared(method.body)).toSet))
      case lambda: JavaLambdaExpression => Vector(Scope(range.start, range.end, (lambda.parameters ++ declared(lambda.body)).toSet))
      case owner: JavaClassDef => Vector(Scope(range.start, range.end,
        owner.body.statements.collect { case field: JavaVariableDeclaration => field.name }.toSet))
      case _ => Vector.empty
    }
    own ++ node.children.flatMap(javaScopes)
  }

  private def javaSource(code: String, from: String, to: String): Option[String] = {
    val parsed = SourceParsing.parse(code, SourceLanguage.Java)
    parsed.syntax.toOption.filter(_.unreadable.isEmpty).map { syntax =>
      val scopes = javaScopes(syntax.sourceMap.root)
      def typeName(lexeme: Lexeme) = lexeme.word && !javaKeywords(lexeme.text)
      val words = occurrences(lexemes(parsed.tokens, python = false), from) { occurrence =>
        val (previous, next, afterNext, before) = (occurrence.at(-1), occurrence.at(1), occurrence.at(2), occurrence.before)
        if before.contains(".") then false
        else if next.exists(_.is("(")) then
          // `new Box(…)` and the constructor declaration `Box(…) {`; any other `Box(…)` calls or declares a method.
          before.contains("new") || (before.forall(text => Set("public", "private", "protected", "{", "}", ";")(text)) &&
            occurrence.afterGroup.exists(lexeme => lexeme.is("{") || lexeme.is("throws")))
        else if before.exists(javaTypeContext) || next.exists(typeName) || (next.exists(_.is("[")) && afterNext.exists(_.is("]"))) ||
          // A type argument: `List<Box>`, `Map<String, Box>`, `Map<Box, …>`.
          ((before.contains("<") || before.contains(",")) && next.exists(_.is(">"))) || (before.contains("<") && next.exists(_.is(","))) ||
          (before.contains("(") && next.exists(_.is(")")) && afterNext.exists(lexeme => lexeme.word || lexeme.is("("))) then true
        else if previous.exists(lexeme => typeName(lexeme) || lexeme.is(">") || lexeme.is("]")) &&
          next.exists(lexeme => Set("=", ";", ",", ")", ":")(lexeme.text)) then false
        else !scopes.exists(_.binds(occurrence.word.start, from))
      }
      renamed(code, words, to)
    }
  }

  /** Each Java source with the class `from` renamed to `to` (the class's own source and those that use it). */
  def java(sources: Seq[String], from: String, to: String): Option[Seq[String]] =
    sources.foldRight(Option(List.empty[String]))((code, done) => done.flatMap(rest => javaSource(code, from, to).map(_ :: rest)))

  // Python

  private def children(node: PyAST): Seq[PyAST] = node.getChildren().collect { case child: PyAST => child }

  /** Names a body assigns, without those of nested functions and classes. */
  private def assigned(node: PyAST): Seq[String] = node match {
    case _: PyFunctionDef | _: PyClassDef => Nil
    case PySimpleAssignment(target, value) => Option.when(target.locationString.isEmpty)(target.identifier).toSeq ++ value.toSeq.flatMap(assigned)
    case PyAugAssignment(target, _, value) => Option.when(target.locationString.isEmpty)(target.identifier).toSeq ++ assigned(value)
    case loop: PyForStatement => (loop.elementExpression match {
      case PyTarget(name, Nil, None, _) => Seq(name)
      case _ => Nil
    }) ++ children(loop).flatMap(assigned)
    case other => children(other).flatMap(assigned)
  }

  private def pythonScopes(syntax: PythonSyntax): Vector[Scope] = {
    def visit(node: PyAST): Vector[Scope] = {
      val own = node match {
        case function: PyFunctionDef => syntax.sourceMap.rangeOf(function).map(range => Scope(range.start, range.end,
          (function.parameters.collect { case PySimpleAssignment(target, _) => target.identifier } ++ assigned(function.block)).toSet)).toVector
        case _ => Vector.empty
      }
      own ++ children(node).flatMap(visit)
    }
    visit(syntax.program)
  }

  /** Module names other than the class: assigned variables and functions defined at the top level. */
  private def moduleNames(syntax: PythonSyntax): Set[String] =
    (assigned(syntax.program) ++ syntax.program.statements.map(_.statement).collect { case function: PyFunctionDef => function.name }).toSet

  /** Each Python source with the class `from` renamed to `to`; the sources together form one module. */
  def python(sources: Seq[String], from: String, to: String): Option[Seq[String]] = {
    val parsed = sources.map(code => code -> SourceParsing.parse(code, SourceLanguage.Python))
    def readable(node: PyAST): Boolean = !node.isInstanceOf[PyUnparsableStatement] && children(node).forall(readable)
    val syntaxes = parsed.map(_._2.syntax.toOption.filter(syntax => readable(syntax.program)))
    Option.when(syntaxes.forall(_.nonEmpty)) {
      val shadowedEverywhere = syntaxes.flatten.exists(moduleNames(_)(from))
      parsed.zip(syntaxes.flatten).map { case ((code, source), syntax) =>
        val scopes = pythonScopes(syntax)
        val words = occurrences(lexemes(source.tokens, python = true), from) { occurrence =>
          val (beforePrevious, previous, next, afterNext, before) =
            (occurrence.at(-2), occurrence.at(-1), occurrence.at(1), occurrence.at(2), occurrence.before)
          val word = occurrence.word
          val statementStart = previous.forall(lexeme => Set("\n", ";", "(", ",")(lexeme.text))
          if before.contains(".") || before.contains("def") then false
          else if before.contains("class") then true
          else if word.parameter && previous.forall(lexeme => Set("(", ",", "*")(lexeme.text)) then false
          else if before.contains(":") || (before.contains(">") && beforePrevious.exists(_.is("-"))) then true
          else if before.exists(Set("for", "import", "as", "global", "nonlocal", "del")) then false
          else if next.exists(_.is("=")) && !afterNext.exists(_.is("=")) && statementStart then false
          else !shadowedEverywhere && !scopes.exists(_.binds(word.start, from))
        }
        renamed(code, words, to)
      }
    }
  }
}
