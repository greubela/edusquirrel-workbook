package it.evadid.facades.internal

import it.evadid.facades.CodeMirror.Api as CodeMirrorApi
import it.evadid.vm.naming.SourceNames
import scala.scalajs.js
import CodeMirrorApi.*

private[evadid] object CodeMirrorHighlighting {
  // Words of every highlighted language (Python, Java, Scala, C/C++ of Arduino) left unmarked: not SourceNames.reservedWords,
  // which holds only the languages programs are written in.
  private val reservedIdentifiers = Set(
    "if", "else", "elif", "for", "while", "do", "switch", "case", "default", "break", "continue", "return",
    "int", "void", "char", "float", "double", "long", "short", "bool", "boolean", "byte", "word", "string",
    "const", "static", "unsigned", "signed", "struct", "class", "public", "private", "protected",
    "true", "false", "True", "False", "NULL", "nullptr", "None", "sizeof", "typedef", "enum", "volatile",
    "def", "import", "from", "as", "pass", "and", "or", "not", "in", "is", "with", "try", "except",
    "finally", "raise", "yield", "lambda", "global", "nonlocal", "assert", "async", "await",
    "self", "cls", "new", "delete", "this", "using", "namespace", "template", "typename", "virtual",
    "override", "inline", "extern", "auto", "include", "define", "ifdef", "ifndef", "endif",
    "object", "val", "var", "extends", "trait", "then", "match", "catch", "throw", "sealed", "abstract", "final"
  )
  private val accentIdentifiers = Set("HIGH", "LOW", "INPUT", "OUTPUT", "INPUT_PULLUP", "LED_BUILTIN")

  def extension(styleComments: Boolean = false): Extension = {
    val decorations: js.Function1[IdentifierPlugin, DecorationSet] = _.decorations
    Libraries.ViewPlugin.define(
      (view: View) => new IdentifierPlugin(view, styleComments),
      js.Dynamic.literal(decorations = decorations)
    )
  }

  private class IdentifierPlugin(view: View, styleComments: Boolean) extends js.Object {
    var decorations: DecorationSet = buildDecorations(view, styleComments)

    def update(update: ViewUpdate): Unit = {
      var reconfigured = false
      var index = 0
      while (index < update.transactions.length && !reconfigured) {
        reconfigured = update.transactions(index).reconfigured
        index += 1
      }
      // A background parse that finishes later changes which words lie in comments and strings.
      val reparsed = Libraries.syntaxTree(update.startState) ne Libraries.syntaxTree(update.state)
      if (update.docChanged || update.viewportChanged || reconfigured || reparsed)
        decorations = buildDecorations(update.view, styleComments)
    }
  }

  // Parsers name the nodes `LineComment` and `StringLiteral`, line-by-line modes `comment` and `string`.
  private def isComment(node: SyntaxNode): Boolean = node.name.toLowerCase.contains("comment")

  private def isText(node: SyntaxNode): Boolean = node.name.toLowerCase match {
    case "charliteral" | "character" => true
    case name => name.contains("string")
  }

  private def isInCommentOrString(state: State, position: Int): Boolean = {
    var node: SyntaxNode | Null = Libraries.syntaxTree(state).resolveInner(position, -1)
    while (node != null) {
      val current = node.asInstanceOf[SyntaxNode]
      if (isComment(current) || isText(current)) return true
      node = current.parent
    }
    false
  }

  private def nextNonSpaceChar(doc: Text, position: Int): String = {
    val text = doc.sliceString(position, math.min(position + 32, doc.length))
    val matched = new js.RegExp("^\\s*(.)").exec(text)
    if (matched == null) "" else matched(1).getOrElse("")
  }

  private def buildDecorations(view: View, styleComments: Boolean): DecorationSet = {
    val ranges = new js.Array[js.Object]()
    val doc = view.state.doc
    val brackets = new js.RegExp("[{}[\\]()]", "g")
    var rangeIndex = 0
    while (rangeIndex < view.visibleRanges.length) {
      val visible = view.visibleRanges(rangeIndex)
      if styleComments then Libraries.syntaxTree(view.state).iterate(js.Dynamic.literal(
        from = visible.from, to = visible.to,
        enter = ((node: SyntaxNode) => {
          if isComment(node) then {
            val from = math.max(node.from, visible.from)
            val to = math.min(node.to, visible.to)
            if from < to then ranges.push(Libraries.Decoration.mark(js.Dynamic.literal(`class` = "cm-comment")).range(from, to))
            false
          } else true
        }): js.Function1[SyntaxNode, Boolean]
      ))
      val text = doc.sliceString(visible.from, visible.to)
      SourceNames.nameSpans(text).foreach { (from, to) =>
        val word = text.substring(from, to)
        val start = visible.from + from
        val end = visible.from + to
        if (!reservedIdentifiers(word) && !isInCommentOrString(view.state, start)) {
          val nextChar = nextNonSpaceChar(doc, end)
          val cssClass =
            if (word.contains("TODO")) "cm-todo-token"
            else if (word == "receive_go" && nextChar == "(") "cm-receive-go"
            else if (nextChar == "(" || nextChar == "." || accentIdentifiers(word)) "cm-accent-name"
            else "cm-plain-name"
          ranges.push(Libraries.Decoration.mark(js.Dynamic.literal(`class` = cssClass)).range(start, end))
        }
      }

      brackets.lastIndex = 0
      var matched = brackets.exec(text)
      while (matched != null) {
        val start = visible.from + matched.index
        if (!isInCommentOrString(view.state, start))
          ranges.push(Libraries.Decoration.mark(js.Dynamic.literal(`class` = "cm-plain-name")).range(start, start + 1))
        matched = brackets.exec(text)
      }
      rangeIndex += 1
    }
    Libraries.Decoration.set(ranges, true)
  }
}
