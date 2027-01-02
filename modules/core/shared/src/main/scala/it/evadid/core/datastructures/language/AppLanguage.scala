package it.evadid.core.datastructures.language

import upickle.default.*
import upickle.implicits.key

/** A human or programming language, saved by the literal in its `@key`, which is also its `name`. */
sealed trait AppLanguage derives ReadWriter {
  val name: String
}

object AppLanguage {

  /** `localeCode` names the language's files: the workbook's language maps (`map-<code>.json`) and the locales of the
    * bundled Snap distribution, which are not all ISO codes (`ua`, `dk`).
    */
  sealed trait HumanLanguage(val name: String, val localeCode: String) extends AppLanguage derives ReadWriter

  /** `fileEnding` (without the dot) names the files of downloaded projects in this language. */
  sealed trait ProgrammingLanguage(val name: String, val fileEnding: String, val asJsLanguage: Option[String]) extends AppLanguage derives ReadWriter


  /** Every language, in display order. */
  def allLanguages: Seq[AppLanguage] = humanLanguages ++ programmingLanguages

  val humanLanguages: Seq[HumanLanguage] = Seq(English, German, French, Ukrainian, Russian, Turkish, Danish, Spanish)
  val programmingLanguages: Seq[ProgrammingLanguage] = Seq(Python, Java, Scala, JavaScript, SnapLanguage, Cpp, C, ArduinoC, SQL, Rust, Lisp, EvaLanguage)


  @key("English") case object English extends HumanLanguage("English", "en")

  @key("German") case object German extends HumanLanguage("German", "de")

  @key("French") case object French extends HumanLanguage("French", "fr")

  @key("Ukrainian") case object Ukrainian extends HumanLanguage("Ukrainian", "ua")

  @key("Russian") case object Russian extends HumanLanguage("Russian", "ru")

  @key("Turkish") case object Turkish extends HumanLanguage("Turkish", "tr")

  @key("Danish") case object Danish extends HumanLanguage("Danish", "dk")

  @key("Spanish") case object Spanish extends HumanLanguage("Spanish", "es")


  @key("Snap") case object SnapLanguage extends ProgrammingLanguage("Snap", "xml", None)

  @key("Python") case object Python extends ProgrammingLanguage("Python", "py", Some("python"))

  @key("Java") case object Java extends ProgrammingLanguage("Java", "java", Some("java"))

  @key("Scala") case object Scala extends ProgrammingLanguage("Scala", "scala", Some("scala"))

  @key("JavaScript") case object JavaScript extends ProgrammingLanguage("JavaScript", "js", Some("javascript"))

  @key("Rust") case object Rust extends ProgrammingLanguage("Rust", "rs", None)

  @key("LISP") case object Lisp extends ProgrammingLanguage("LISP", "lisp", None)

  @key("C++") case object Cpp extends ProgrammingLanguage("C++", "cpp", Some("cpp"))

  @key("C") case object C extends ProgrammingLanguage("C", "c", Some("c"))

  /** The Arduino dialect: C++ with `String`, `setup`/`loop` and the Arduino library; a language of its own, not C. */
  @key("Arduino C") case object ArduinoC extends ProgrammingLanguage("Arduino C", "ino", Some("cpp"))

  @key("SQL") case object SQL extends ProgrammingLanguage("SQL", "sql", Some("sql"))

  @key("Eva Language") case object EvaLanguage extends ProgrammingLanguage("Eva Language", "evacode", None)
}
