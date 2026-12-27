package it.evadid.core.datastructures.language

import it.evadid.core.util.io.Serializer
import it.evadid.core.util.error.SerializedException
import scala.reflect.ClassTag
import upickle.default.*

sealed trait AppLanguage {
  val name: String
}

object AppLanguage {

  given ser: Serializer[AppLanguage] = new Serializer[AppLanguage]() {

    override def serialize(obj: AppLanguage): String = obj.name

    override def deserialize(str: String): AppLanguage = {
      val res = allLanguages.find(_.name.toLowerCase == str.toLowerCase)
      if (res.nonEmpty) res.get
      else throw SerializedException(s"Applangauge '${str}' is unknown, cannot parse!")
    }
  }

  given rw: ReadWriter[AppLanguage] = ser.uPickleReadWrite

  /** A language of kind `L`; a saved language of another kind is rejected. */
  private def narrowed[L <: AppLanguage](kind: String)(using tag: ClassTag[L]): ReadWriter[L] =
    ser.map[L](language => tag.unapply(language).getOrElse(throw SerializedException(s"${language.name} is not a $kind language")), identity).uPickleReadWrite

  given rwH: ReadWriter[HumanLanguage] = narrowed[HumanLanguage]("human")

  given rwP: ReadWriter[ProgrammingLanguage] = narrowed[ProgrammingLanguage]("programming")

  /** `localeCode` names the language's files: the workbook's language maps (`map-<code>.json`) and the locales of the
    * bundled Snap distribution, which are not all ISO codes (`ua`, `dk`).
    */
  sealed trait HumanLanguage(val name: String, val localeCode: String) extends AppLanguage

  /** `fileEnding` (without the dot) names the files of downloaded projects in this language. */
  sealed trait ProgrammingLanguage(val name: String, val fileEnding: String, val asJsLanguage: Option[String]) extends AppLanguage


  /** Every language, in display order. */
  def allLanguages: Seq[AppLanguage] = humanLanguages ++ programmingLanguages

  val humanLanguages: Seq[HumanLanguage] = Seq(English, German, French, Ukrainian, Russian, Turkish, Danish, Spanish)
  val programmingLanguages: Seq[ProgrammingLanguage] = Seq(Python, Java, JavaScript, SnapLanguage, Cpp, C, ArduinoC, SQL, Rust, Lisp, EvaLanguage)


  case object English extends HumanLanguage("English", "en")

  case object German extends HumanLanguage("German", "de")

  case object French extends HumanLanguage("French", "fr")

  case object Ukrainian extends HumanLanguage("Ukrainian", "ua")

  case object Russian extends HumanLanguage("Russian", "ru")

  case object Turkish extends HumanLanguage("Turkish", "tr")

  case object Danish extends HumanLanguage("Danish", "dk")

  case object Spanish extends HumanLanguage("Spanish", "es")


  case object SnapLanguage extends ProgrammingLanguage("Snap", "xml", None)

  case object Python extends ProgrammingLanguage("Python", "py", Some("python"))

  case object Java extends ProgrammingLanguage("Java", "java", Some("java"))

  case object JavaScript extends ProgrammingLanguage("JavaScript", "js", Some("javascript"))

  case object Rust extends ProgrammingLanguage("Rust", "rs", None)

  case object Lisp extends ProgrammingLanguage("LISP", "lisp", None)

  case object Cpp extends ProgrammingLanguage("C++", "cpp", Some("cpp"))

  case object C extends ProgrammingLanguage("C", "c", Some("c"))

  /** The Arduino dialect: C++ with `String`, `setup`/`loop` and the Arduino library; a language of its own, not C. */
  case object ArduinoC extends ProgrammingLanguage("Arduino C", "ino", Some("cpp"))

  case object SQL extends ProgrammingLanguage("SQL", "sql", Some("sql"))

  case object EvaLanguage extends ProgrammingLanguage("Eva Language", "evacode", None)
}
