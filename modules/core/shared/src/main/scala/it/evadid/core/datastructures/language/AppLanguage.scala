package it.evadid.core.datastructures.language

import it.evadid.core.util.io.Serializer
import it.evadid.core.util.io.serializer.ConstructorLikeSerializer
import it.evadid.distribution.command.SerializedException
import upickle.default.*

sealed trait AppLanguage {
  val name: String
}

object AppLanguage {

  given ser: Serializer[AppLanguage] = new Serializer[AppLanguage]() {

    override def serialize(obj: AppLanguage): String = obj.name

    override def deserialize(str: String): AppLanguage = {
      val res =  allLanguages.find(_.name.toLowerCase == str.toLowerCase)
      if(res.nonEmpty) res.get
      else throw SerializedException(s"Applangauge '${str}' is unknown, cannot parse!")
    }
  }

  given rw: ReadWriter[AppLanguage] = ser.uPickleReadWrite

  /** A language of kind `L`; a saved language of another kind is rejected. */
  private def narrowed[L <: AppLanguage](kind: String)(using tag: scala.reflect.ClassTag[L]): ReadWriter[L] =
    ser.map[L](language => tag.unapply(language).getOrElse(throw SerializedException(s"${language.name} is not a $kind language")), identity).uPickleReadWrite

  given rwH: ReadWriter[HumanLanguage] = narrowed[HumanLanguage]("human")
  given rwP: ReadWriter[ProgrammingLanguage] = narrowed[ProgrammingLanguage]("programming")
  given rwS: ReadWriter[SpecialLanguage] = narrowed[SpecialLanguage]("special")
  
  sealed trait HumanLanguage(val name: String, val nameAbbr: String) extends AppLanguage

  /** `fileEnding` (without the dot) names the files of downloaded projects in this language. */
  sealed trait ProgrammingLanguage(val name: String, val fileEnding: String, val asJsLanguage: Option[String]) extends AppLanguage

  sealed trait SpecialLanguage(val name: String) extends AppLanguage

  case object UniversalLanguage extends SpecialLanguage("Universal")

  def default(): HumanLanguage = English

  def allLanguages: Set[AppLanguage] = humanLanguages ++ programmingLanguages ++ List(UniversalLanguage)

  val humanLanguages: Set[HumanLanguage] = Set(English, German, French, Ukrainian, Russian, Turkish, Danish, Spanish)
  val programmingLanguages: Set[ProgrammingLanguage] = Set(SnapLanguage, Python, Java, JavaScript, Rust, Lisp, Cpp, C, SQL, EvaLanguage)



  case object English extends HumanLanguage("English", "EN")

  case object German extends HumanLanguage("German", "DE")

  case object French extends HumanLanguage("French", "FR")

  case object Ukrainian extends HumanLanguage("Ukrainian", "UK")

  case object Russian extends HumanLanguage("Russian", "UK")

  case object Turkish extends HumanLanguage("Turkish", "TR")

  case object Danish extends HumanLanguage("Danish", "DK")

  case object Spanish extends HumanLanguage("Spanish", "ES")


  case object SnapLanguage extends ProgrammingLanguage("Snap", "xml", None)

  case object Python extends ProgrammingLanguage("Python", "py", Some("python"))

  case object Java extends ProgrammingLanguage("Java", "java", Some("java"))

  case object JavaScript extends ProgrammingLanguage("JavaScript", "js", None)

  case object Rust extends ProgrammingLanguage("Rust", "rs", None)

  case object Lisp extends ProgrammingLanguage("LISP", "lisp", None)

  case object Cpp extends ProgrammingLanguage("C++", "cpp", Some("cpp"))

  case object C extends ProgrammingLanguage("C", "c", Some("c"))

  case object SQL extends ProgrammingLanguage("SQL", "sql", Some("sql"))

  case object EvaLanguage extends ProgrammingLanguage("Eva Language", "evacode", None)

  val turtleStitchLangMap: Map[HumanLanguage, String] = Map(
    English -> "en",
    German -> "de",
    French -> "fr",
    Ukrainian -> "ua",
    Russian -> "ru",
    Turkish -> "tr",
    Danish -> "dk",
    Spanish -> "es"
  )
}
