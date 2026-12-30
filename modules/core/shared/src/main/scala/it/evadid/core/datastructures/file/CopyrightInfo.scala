package it.evadid.core.datastructures.file

import it.evadid.core.util.error.SerializedException
import upickle.default.*

import CopyrightInfo.{AuthorInfo, LicenceInfo}
import it.evadid.core.datastructures.language.LanguageMap

import it.evadid.core.datastructures.language.*
import it.evadid.core.datastructures.language.AppLanguage.*
import upickle.implicits.key

case class CopyrightInfo(licenceInfo: LicenceInfo, authorInfo: AuthorInfo) derives ReadWriter {

}


object CopyrightInfo {

  lazy val fromAi = CopyrightInfo(CC_LICENCE, AiGenerated())

  sealed trait LicenceInfo(val licenceName: String, val licenceDescription: LanguageMap[HumanLanguage]) derives ReadWriter

  @key("UnknownLicence")
  case object UnknownLicence extends LicenceInfo("Unknown Licence", LanguageMap.universalMap("[Unknown Licence]"))

  @key("CC_LICENCE")
  case object CC_LICENCE extends LicenceInfo("CC Licence", LanguageMap.universalMap("[CC Licence]"))

  sealed trait AuthorInfo() derives ReadWriter {
    def getName: Option[String]
  }

  @key("UnknownAuthorInfo")
  case class UnknownAuthorInfo() extends AuthorInfo derives ReadWriter {
    override def getName: Option[String] = None
  }

  @key("AuthorNameInfo")
  case class AuthorNameInfo(name: String) extends AuthorInfo derives ReadWriter {
    override def getName: Option[String] = Some(name)
  }

  @key("AiGenerated")
  case class AiGenerated() extends AuthorInfo derives ReadWriter {
    override def getName: Option[String] = Some("AiGenerated")
  }

  def plattformCopyrightInfo(authorName: String = "André Greubel"): CopyrightInfo = {
    CopyrightInfo(UnknownLicence, AuthorNameInfo(authorName))
  }

  val unknownCopyrightInfo: CopyrightInfo = CopyrightInfo(UnknownLicence, UnknownAuthorInfo())

  /** The authored name of `licence`. */
  private def licenceName(licence: LicenceInfo): String = licence match {
    case CC_LICENCE => "cc"
    case UnknownLicence => "unknown"
  }
  private val licenceNames: Seq[(String, LicenceInfo)] = Seq(CC_LICENCE, UnknownLicence).map(licence => licenceName(licence) -> licence)
  /** Authored names of the authors that are no name. */
  private val unknownAuthor = "unknown"
  private val aiAuthor = "ai"

  /** How a copyright is authored in a language map, for messages. */
  val authoredForm: String =
    s"""{"licence": ${licenceNames.map(_._1).mkString("\"", "\" | \"", "\"")}, "author": a name | "$aiAuthor" | "$unknownAuthor"}"""

  /** A copyright as a language map authors it ([[authoredForm]]). */
  def readAuthored(value: ujson.Value): CopyrightInfo = {
    def fail: Nothing = throw SerializedException(s"A copyright is $authoredForm, not $value")
    val fields = value.objOpt.getOrElse(fail)
    if fields.keySet != Set("licence", "author") then fail
    val licence = fields("licence").strOpt.flatMap(name => licenceNames.find(_._1.equalsIgnoreCase(name.trim))).map(_._2).getOrElse(fail)
    val author = fields("author").strOpt.map(_.trim).filter(_.nonEmpty).getOrElse(fail) match {
      case name if name.equalsIgnoreCase(unknownAuthor) => UnknownAuthorInfo()
      case name if name.equalsIgnoreCase(aiAuthor) => AiGenerated()
      case name => AuthorNameInfo(name)
    }
    CopyrightInfo(licence, author)
  }

  /** `copyright` in the authored form [[readAuthored]] reads. */
  def writeAuthored(copyright: CopyrightInfo): ujson.Value = ujson.Obj(
    "licence" -> licenceName(copyright.licenceInfo),
    "author" -> (copyright.authorInfo match {
      case UnknownAuthorInfo() => unknownAuthor
      case AiGenerated() => aiAuthor
      case AuthorNameInfo(name) => name
    }))


}
