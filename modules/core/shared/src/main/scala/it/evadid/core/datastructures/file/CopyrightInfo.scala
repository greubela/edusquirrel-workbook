package it.evadid.core.datastructures.file

import it.evadid.core.util.error.SerializedException
import upickle.default.*

import CopyrightInfo.{AiGenerated, AuthorInfo, LicenceInfo, UnknownLicence}
import it.evadid.core.datastructures.language.LanguageMap

import it.evadid.core.datastructures.language.*
import it.evadid.core.datastructures.language.AppLanguage.*
import upickle.implicits.key

/** Who made something, under which licence, and the address it was taken from. */
case class CopyrightInfo(licenceInfo: LicenceInfo, authorInfo: AuthorInfo, source: Option[String] = None) derives ReadWriter {

  /** The credit shown with it: author and licence, each only where known, else its source; none where nothing is known.
    * `aiGenerated` names an AI as the author.
    */
  def credit(aiGenerated: String): Option[String] = {
    val author = authorInfo match {
      case AiGenerated() => Some(aiGenerated)
      case named => named.getName
    }
    val licence = Option.when(licenceInfo != UnknownLicence)(licenceInfo.licenceName)
    val known = author.toSeq ++ licence
    if known.nonEmpty then Some(known.mkString(", ")) else source
  }
}


object CopyrightInfo {

  lazy val fromAi = CopyrightInfo(CC_LICENCE, AiGenerated())

  /** `authoredName` names the licence in a language map ([[readAuthored]]). */
  sealed trait LicenceInfo(val licenceName: String, val licenceDescription: LanguageMap[HumanLanguage], val authoredName: String) derives ReadWriter

  @key("UnknownLicence")
  case object UnknownLicence extends LicenceInfo("Unknown Licence", LanguageMap.universalMap("[Unknown Licence]"), "unknown")

  @key("CC_LICENCE")
  case object CC_LICENCE extends LicenceInfo("CC", LanguageMap.universalMap("[CC Licence]"), "cc")

  @key("CC_BY_SA_2")
  case object CC_BY_SA_2 extends LicenceInfo("CC BY-SA 2.0", LanguageMap.universalMap("[CC BY-SA 2.0]"), "cc-by-sa-2.0")

  @key("CC_BY_SA_3")
  case object CC_BY_SA_3 extends LicenceInfo("CC BY-SA 3.0", LanguageMap.universalMap("[CC BY-SA 3.0]"), "cc-by-sa-3.0")

  @key("CC_BY_NC_SA_4")
  case object CC_BY_NC_SA_4 extends LicenceInfo("CC BY-NC-SA 4.0", LanguageMap.universalMap("[CC BY-NC-SA 4.0]"), "cc-by-nc-sa-4.0")

  @key("PUBLIC_DOMAIN")
  case object PUBLIC_DOMAIN extends LicenceInfo("Public Domain", LanguageMap.universalMap("[Public Domain]"), "public-domain")

  /** The licence of unsplash.com: free to use and edit, but no CC licence. */
  @key("UNSPLASH")
  case object UNSPLASH extends LicenceInfo("Unsplash", LanguageMap.universalMap("[Unsplash Licence]"), "unsplash")

  /** Someone else's work without a free licence, shown with its author and source; not to be passed on under ours. */
  @key("THIRD_PARTY")
  case object THIRD_PARTY extends LicenceInfo("All rights reserved", LanguageMap.universalMap("[All rights reserved]"), "third-party")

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

  private val licences: Seq[LicenceInfo] = Seq(CC_LICENCE, CC_BY_SA_2, CC_BY_SA_3, CC_BY_NC_SA_4, PUBLIC_DOMAIN, UNSPLASH, THIRD_PARTY, UnknownLicence)
  /** Authored names of the authors that are no name. */
  private val unknownAuthor = "unknown"
  private val aiAuthor = "ai"

  /** How a copyright is authored in a language map, for messages. */
  val authoredForm: String =
    s"""{"licence": ${licences.map(_.authoredName).mkString("\"", "\" | \"", "\"")}, "author": a name | "$aiAuthor" | "$unknownAuthor", "source": an optional web address}"""

  /** A copyright as a language map authors it ([[authoredForm]]). */
  def readAuthored(value: ujson.Value): CopyrightInfo = {
    def fail: Nothing = throw SerializedException(s"A copyright is $authoredForm, not $value")
    val fields = value.objOpt.getOrElse(fail).map((key, field) => key.toLowerCase -> field).toMap
    if fields.keySet - "source" != Set("licence", "author") then fail
    val licence = fields("licence").strOpt.flatMap(name => licences.find(_.authoredName.equalsIgnoreCase(name.trim))).getOrElse(fail)
    val author = fields("author").strOpt.map(_.trim).filter(_.nonEmpty).getOrElse(fail) match {
      case name if name.equalsIgnoreCase(unknownAuthor) => UnknownAuthorInfo()
      case name if name.equalsIgnoreCase(aiAuthor) => AiGenerated()
      case name => AuthorNameInfo(name)
    }
    // Shown as a link, so only a web address, no `javascript:` one.
    val source = fields.get("source").map(_.strOpt.filter(_.matches("https?://\\S+")).getOrElse(fail))
    CopyrightInfo(licence, author, source)
  }

  /** `copyright` in the authored form [[readAuthored]] reads. */
  def writeAuthored(copyright: CopyrightInfo): ujson.Value = ujson.Obj.from(Seq(
    "licence" -> copyright.licenceInfo.authoredName,
    "author" -> (copyright.authorInfo match {
      case UnknownAuthorInfo() => unknownAuthor
      case AiGenerated() => aiAuthor
      case AuthorNameInfo(name) => name
    })).map((key, name) => key -> ujson.Str(name)) ++ copyright.source.map(address => "source" -> ujson.Str(address)))


}
