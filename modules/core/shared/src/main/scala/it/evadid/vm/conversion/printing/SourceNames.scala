package it.evadid.vm.conversion.printing

import it.evadid.core.datastructures.language.AppLanguage.{English, HumanLanguage, Java, ProgrammingLanguage, Python}
import it.evadid.vm.naming.{BeEntityName, NamingStyle}

/** How writers spell a program's names in a target language. */
private[vm] object SourceNames {
  /** Words a program cannot use as names, per target language: its keywords and literal words, which editors also
    * complete ([[it.evadid.vm.conversion.views.MemberCompletion.names]]).
    */
  val reservedWords: Map[ProgrammingLanguage, Set[String]] = Map(
    Python -> Set("False", "None", "True", "and", "as", "assert", "async", "await", "break", "class", "continue", "def",
      "del", "elif", "else", "except", "finally", "for", "from", "global", "if", "import", "in", "is", "lambda",
      "nonlocal", "not", "or", "pass", "raise", "return", "try", "while", "with", "yield"),
    Java -> Set("abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const", "continue",
      "default", "do", "double", "else", "enum", "extends", "final", "finally", "float", "for", "goto", "if", "implements",
      "import", "instanceof", "int", "interface", "long", "native", "new", "package", "private", "protected", "public",
      "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this", "throw", "throws", "transient",
      "try", "void", "volatile", "while", "true", "false", "null", "_"))

  /** A name as the target language can spell it: a reserved word gets a trailing underscore (`new` → `new_`). */
  def identifier(name: String, language: ProgrammingLanguage): String =
    if reservedWords.get(language).exists(_.contains(name)) then name + "_" else name

  /** The Python name of `name` in `humanLanguage`: snake case, a reserved word with a trailing underscore (`from_`).
    * The Python writer, the interpreter, the unit-test harness and the Snap conversion all name an entity by it, so a
    * test calls a function by the name the written Python defines.
    */
  def python(name: BeEntityName, humanLanguage: HumanLanguage = English): String =
    identifier(name.getNameIn(humanLanguage, NamingStyle.SnakeCase).trim, Python)
}
