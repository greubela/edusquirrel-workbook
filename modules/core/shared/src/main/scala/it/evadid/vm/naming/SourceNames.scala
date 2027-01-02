package it.evadid.vm.naming

import it.evadid.core.datastructures.language.AppLanguage.{ArduinoC, English, HumanLanguage, Java, ProgrammingLanguage, Python, Scala}

/** How writers spell a program's names in a target language: the one rule for a name the language cannot use as the
  * program has it. Such a name gets a trailing underscore (`new` → `new_`, a class `math` → `Math_` in Java), wherever
  * the writer writes it, and the writer reports it (`names-kept-apart`, [[it.evadid.vm.conversion.writing.NamesKeptApart]]).
  * Reading the underscore back gives the plain name again (the naming styles drop it), so a name is kept apart only in
  * the language that needs it.
  */
object SourceNames {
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
      "try", "void", "volatile", "while", "true", "false", "null", "_"),
    Scala -> Set("abstract", "case", "catch", "class", "def", "do", "else", "enum", "export", "extends", "false", "final", "finally",
      "for", "given", "if", "implicit", "import", "lazy", "match", "new", "null", "object", "override", "package", "private",
      "protected", "return", "sealed", "super", "then", "this", "throw", "trait", "true", "try", "type", "val", "var", "while",
      "with", "yield", "_"),
    ArduinoC -> Set("auto", "bool", "boolean", "break", "byte", "case", "char", "const", "continue", "default", "delete", "do",
      "double", "else", "enum", "extern", "false", "float", "for", "goto", "if", "inline", "int", "long", "new", "nullptr", "NULL",
      "register", "return", "short", "signed", "sizeof", "static", "struct", "switch", "this", "true", "typedef", "union",
      "unsigned", "void", "volatile", "while", "word"))

  /** Names of the language's own library that its writer writes unqualified (built-ins, imported functions and modules,
    * library classes and types), so a program's name spelled the same would hide them: a class `Math` would turn
    * Java's `Math.pow(2, 3)` into a call of the program's class, a function `print` would call itself in Python.
    * Libraries a program holds as dependencies (`Turtle`, `fetch_text`) are the program's own definitions, not listed.
    * `WritingPatternsSpec` checks that every call the writers spell this way is listed.
    */
  val libraryNames: Map[ProgrammingLanguage, Set[String]] = Map(
    Python -> (Set("Any", "ClassVar", "abs", "bool", "chr", "date", "dict", "float", "input", "int", "len", "list", "math", "max", "min",
      "ord", "pow", "print", "randint", "random", "range", "set", "sqrt", "str", "sys", "turtle") ++
      ErrorNames.classesOf(Python).keySet),
    Java -> (Set("ArrayList", "Arrays", "Boolean", "Character", "Collections", "Date", "Double", "HashMap", "HashSet", "Integer",
      "LinkedHashMap", "LinkedHashSet", "List", "Map", "Math", "Object", "Set", "String", "System", "Void") ++
      ErrorNames.classesOf(Java).keySet),
    Scala -> (Set("Any", "Array", "ArrayBuffer", "Boolean", "Char", "Double", "Int", "LinkedHashMap", "LinkedHashSet", "List", "Map", "Math",
      "Option", "Seq", "Set", "String", "System", "Unit", "Vector", "math", "mutable", "print", "println", "scala") ++
      ErrorNames.classesOf(Scala).keySet),
    ArduinoC -> Set("HIGH", "INPUT", "LOW", "OUTPUT", "PI", "Serial", "String", "abs", "analogRead", "analogWrite", "delay",
      "digitalRead", "digitalWrite", "max", "millis", "min", "pinMode", "random", "sqrt"))

  /** The name of the function a program starts by, in every language: Java's `main` method, Python's and Snap's
    * `main` function, which editors, readers and writers find and write by it.
    */
  val entryFunction: String = "main"

  /** Whether `char` can start a name: a letter (also `ä`, `ß`) or `_`. One rule for every language, for the names
    * editors create and the names readers find in a text: Python and Java read such letters, and a name that only one
    * language could spell (Java's `$`) could not be converted.
    */
  def nameStart(char: Char): Boolean = char.isLetter || char == '_'

  /** Whether `char` can continue a name: a letter, a digit or `_`. */
  def namePart(char: Char): Boolean = char.isLetterOrDigit || char == '_'

  /** Whether `text` is a name by [[nameStart]] and [[namePart]], reserved or not. */
  def isName(text: String): Boolean = text.headOption.exists(nameStart) && text.forall(namePart)

  /** Whether a program written in `language` can name something `name` as typed: a name not reserved there. Editors
    * of a language's text check this; the block editor checks only [[isName]], as the writers keep reserved words apart.
    */
  def validName(name: String, language: ProgrammingLanguage): Boolean =
    isName(name) && !reservedWords.get(language).exists(_.contains(name))

  /** Where the names in `text` stand, in order, as start and end: each run of [[namePart]] that starts with
    * [[nameStart]] (`a1 + 2b` → `a1`).
    */
  def nameSpans(text: String): Iterator[(Int, Int)] =
    text.indices.iterator.filter(index => nameStart(text(index)) && (index == 0 || !namePart(text(index - 1))))
      .map(start => start -> (text.indexWhere(char => !namePart(char), start) match {
        case -1 => text.length
        case end => end
      }))

  /** The names in `text`, in order ([[nameSpans]]). */
  def namesIn(text: String): Iterator[String] = nameSpans(text).map((start, end) => text.substring(start, end))

  /** Why `name` is kept apart in `language`, if it is. */
  def keptApart(name: String, language: ProgrammingLanguage): Option[KeptApart] =
    if reservedWords.get(language).exists(_.contains(name)) then Some(KeptApart.Keyword)
    else Option.when(libraryNames.get(language).exists(_.contains(name)))(KeptApart.LibraryName)

  /** A name as the target language can spell it: a name kept apart gets a trailing underscore (`new` → `new_`). */
  def identifier(name: String, language: ProgrammingLanguage): String =
    if keptApart(name, language).nonEmpty then apart(name) else name

  /** `name` kept apart: with a trailing underscore (`new` → `new_`), which writers and reading add
    * ([[it.evadid.vm.conversion.intrinsics.SharedOperations.reservedNames]]).
    */
  def apart(name: String): String = name + "_"

  /** The name `name` keeps apart, if it is one ([[apart]]: `len_` → `len`). */
  def keptApartFrom(name: String): Option[String] = Option.when(name.length > 1 && apart(name.dropRight(1)) == name)(name.dropRight(1))

  /** The Python name of `name` in `humanLanguage`: snake case, kept apart where Python needs it (`from_`, `print_`).
    * The Python writer, the interpreter, the unit-test harness and the Snap conversion all name an entity by it, so a
    * test calls a function by the name the written Python defines.
    */
  def python(name: BeEntityName, humanLanguage: HumanLanguage = English): String =
    identifier(name.getNameIn(humanLanguage, NamingStyle.SnakeCase).trim, Python)

  /** Why a name is kept apart. */
  enum KeptApart {
    case Keyword, LibraryName
  }
}
