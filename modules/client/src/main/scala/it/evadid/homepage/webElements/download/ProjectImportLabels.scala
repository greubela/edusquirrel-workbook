package it.evadid.homepage.webElements.download

import com.raquo.laminar.api.L.*
import it.evadid.core.datastructures.language.LanguageMapContentId
import it.evadid.workbook.abstractions.InteractionEditorLabel

/** UI strings of [[ProjectImportDialog]]; `{language}`, `{count}` and `{name}` are replaced where they occur. */
final case class ProjectImportLabels(
    button: Signal[String],
    title: Signal[String],
    fileHeading: Signal[String],
    fileHint: Signal[String],
    textHeading: Signal[String],
    readAs: Signal[String],
    detect: Signal[String],
    detected: Signal[String],
    reading: Signal[String],
    empty: Signal[String],
    noProgram: Signal[String],
    readFrom: Signal[String],
    readable: Signal[String],
    unsupported: Signal[String],
    notAllowed: Signal[String],
    replaces: Signal[String],
    confirm: Signal[String],
    cancel: Signal[String]
) {
  /** The preview's texts, resolved together. */
  def allTexts: Signal[ProjectImportLabels.Texts] = Signal.combine(reading, empty, noProgram, readFrom, readable, unsupported, notAllowed,
    replaces).map(ProjectImportLabels.Texts.apply)
}

object ProjectImportLabels {
  /** The preview's texts in one display language. */
  final case class Texts(reading: String, empty: String, noProgram: String, readFrom: String, readable: String, unsupported: String, notAllowed: String,
      replaces: String)

  def fromContent(text: LanguageMapContentId => Signal[String]): ProjectImportLabels = ProjectImportLabels(
    button = text(InteractionEditorLabel.ProjectImport("Button")),
    title = text(InteractionEditorLabel.ProjectImport("Title")),
    fileHeading = text(InteractionEditorLabel.ProjectImport("FileHeading")),
    fileHint = text(InteractionEditorLabel.ProjectImport("FileHint")),
    textHeading = text(InteractionEditorLabel.ProjectImport("TextHeading")),
    readAs = text(InteractionEditorLabel.ProjectImport("ReadAs")),
    detect = text(InteractionEditorLabel.ProjectImport("Detect")),
    detected = text(InteractionEditorLabel.ProjectImport("Detected")),
    reading = text(InteractionEditorLabel.ProjectImport("Reading")),
    empty = text(InteractionEditorLabel.ProjectImport("Empty")),
    noProgram = text(InteractionEditorLabel.ProjectImport("NoProgram")),
    readFrom = text(InteractionEditorLabel.ProjectImport("ReadFrom")),
    readable = text(InteractionEditorLabel.ProjectImport("Readable")),
    unsupported = text(InteractionEditorLabel.ProjectImport("Unsupported")),
    notAllowed = text(InteractionEditorLabel.ProjectImport("NotAllowed")),
    replaces = text(InteractionEditorLabel.ProjectImport("Replaces")),
    confirm = text(InteractionEditorLabel.ProjectImport("Confirm")),
    cancel = text(InteractionEditorLabel.ProjectImport("Cancel"))
  )
}
