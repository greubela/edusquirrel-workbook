package it.evadid.core.datastructures.language

import it.evadid.core.util.io.Serializer
import upickle.ReadWriter


case class LanguageMapContentId(val languageMapId: String, val entryKey: String) {

  assert(languageMapId.trim.toLowerCase == languageMapId, s"languageMapId must be lowercase, but was: $languageMapId!")
  assert(entryKey.trim.toLowerCase == entryKey, s"entryKey must be lowercase, but was: $entryKey!")
  val fullId: String = languageMapId.toLowerCase + "/" + entryKey.toLowerCase

  override final val toString: String = s"ID(${fullId})"
}

object LanguageMapContentId {

  val serializerLangMapId: Serializer[LanguageMapContentId] = Serializer.wrapped("LangMapId", new Serializer[LanguageMapContentId]() {
    override def serialize(obj: LanguageMapContentId): String = obj.fullId

    override def deserialize(str: String): LanguageMapContentId = LanguageMapContentId(str)
  })

  given ReadWriter[LanguageMapContentId] = serializerLangMapId.uPickleReadWrite


  /** The entries of the language map `languageMapId`, by key: how a workbook names the texts of its own map
    * (`private val key = LanguageMapContentId.inGroup(group)`). A map whose texts interactions and renderers read too has
    * a label holder ([[it.evadid.workbook.abstractions.WorkbookContentLabel]], which core utilities cannot name), and
    * its workbook names its texts through that holder instead. */
  def inGroup(languageMapId: String): String => LanguageMapContentId = entryKey => apply(languageMapId, entryKey)

  def apply(languageMapId: String, entryKey: String): LanguageMapContentId =
    new LanguageMapContentId(languageMapId.toLowerCase.trim, entryKey.toLowerCase.trim)

  def apply(fullId: String): LanguageMapContentId = {
    val parts = fullId.split("/")
    if (parts.length == 2) apply(parts(0), parts(1))
    else if (parts.length < 2) throw new IllegalArgumentException(s"Invalid language map identifier: $fullId")
    else apply(parts(0), parts.tail.mkString("/"))
  }

}
