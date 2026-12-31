package it.evadid.workbook.authoring

import it.evadid.workbook.session.user.UserId
import it.evadid.core.datastructures.language.AppLanguage.{HumanLanguage, ProgrammingLanguage}
import it.evadid.core.datastructures.language.serialization.abstractions.{LanguageMapEntry, ParsedTriples}
import it.evadid.core.datastructures.language.{LanguageConfig, LanguageMapContent, LanguageMapContentId, LanguageScope}
import it.evadid.workbook.session.user.User
import it.evadid.workbook.abstractions.{ElementId, WorkbookElement}
import it.evadid.workbook.elements.structure.{Workbook, WorkbookSection}
import it.evadid.workbook.elements.structure.WorkbookSection.WorkbookSectionMetadata
import it.evadid.workbook.serialization.{SerializedWorkbook, WorkbookElementFactory, WorkbookElementSerializable}

import scala.util.Try

/** Where the template dialog adds an element: at `index` among the children of `parentId` (a section or a box). */
final case class InsertionSlot(parentId: ElementId, index: Int)

/** The editor's changes of a [[WorkbookDraft]]: pure transitions to the changed draft, or why the change is refused.
  * A refused change leaves nothing half applied. Every change of the workbook goes through [[changed]], whose
  * construction checks it (ids, the content its elements refer to).
  */
object WorkbookEdits {
  type Edit = Either[WorkbookEditProblem, WorkbookDraft]

  /** `draft` with `workbook`, checked: the workbook is built anew (its constructor checks its references) and must save,
    * which rejects two elements with one id.
    */
  private def changed(draft: WorkbookDraft, workbook: => Workbook): Edit =
    Try {
      val built = WorkbookStructure.relinked(workbook)
      SerializedWorkbook.fromElement(built)
      draft.copy(workbook = built)
    }.toEither.left.map(WorkbookEditProblem.failed)

  private def withTexts(draft: WorkbookDraft, added: Set[LanguageMapEntry]): WorkbookDraft =
    draft.copy(texts = draft.texts.withOverrides(ParsedTriples(added)))

  // ---- workbook settings

  def setLanguages(draft: WorkbookDraft, languages: LanguageConfig): Edit =
    changed(draft, draft.workbook.copy(metadata = draft.workbook.metadata.copy(languages = languages)))

  def setLanguages(draft: WorkbookDraft, human: Seq[HumanLanguage], defaultHuman: Option[HumanLanguage],
      programming: Seq[ProgrammingLanguage], defaultProgramming: Option[ProgrammingLanguage]): Edit =
    // LanguageConfig requires a human language too; refusing here first gives the author a message instead of a throw.
    if human.isEmpty then Left(WorkbookEditProblem.NoHumanLanguage)
    else setLanguages(draft, LanguageConfig(human, defaultHuman.filter(human.contains), programming, defaultProgramming.filter(programming.contains)))

  /** `language` offered by the workbook besides its languages (the editor's "+ language" beside a text's languages). */
  def addHumanLanguage(draft: WorkbookDraft, language: HumanLanguage): Edit = {
    val config = draft.languages
    setLanguages(draft, (config.availableHumanLanguages :+ language).distinct, config.defaultHumanLanguage,
      config.availableProgrammingLanguages, config.defaultProgrammingLanguage)
  }

  /** The authors, by name. */
  def setAuthors(draft: WorkbookDraft, names: Seq[String]): Edit =
    changed(draft, draft.workbook.copy(metadata = draft.workbook.metadata.copy(
      author = names.map(_.trim).filter(_.nonEmpty).map(name => User(name, UserId(WorkbookDraft.groupFor(name)), "")).toSet)))

  // ---- texts

  /** `id`'s text for `language` set to `content`, or removed for `None`. */
  def setText(draft: WorkbookDraft, id: LanguageMapContentId, language: LanguageScope[HumanLanguage], content: Option[LanguageMapContent]): WorkbookDraft = {
    val kept = draft.texts.entries.filterNot(entry => entry.contentId == id && entry.language == language &&
      entry.programmingLanguage == LanguageScope.AllLanguages)
    draft.copy(texts = ParsedTriples(kept ++ content.map(LanguageMapEntry(id, language, LanguageScope.AllLanguages, _))))
  }

  /** `id` as text of `kind`: each language's text kept (an image keeps its one address), the other kind's entries
    * gone. Variants for a programming language, which the editor does not edit, change their kind too and keep their
    * text (an image variant its own address), so that a kind change loses no authored text.
    */
  def setTextKind(draft: WorkbookDraft, id: LanguageMapContentId, kind: TextKind): WorkbookDraft = {
    val (own, others) = draft.texts.entries.partition(_.contentId == id)
    val (general, specific) = own.partition(_.programmingLanguage == LanguageScope.AllLanguages)
    val variants = specific.collect { case entry if !entry.content.isInstanceOf[LanguageMapContent.Code] =>
      entry.copy(content = kind.content(entry.content.asString, Some(entry.content)))
    }
    val languages = draft.languages.availableHumanLanguages.map(LanguageScope.Only(_))
    val textOf = general.map(entry => entry.language -> entry.content.asString).toMap
    val first = textOf.values.headOption.getOrElse("")
    val entries =
      if kind.universal then Set(LanguageMapEntry(id, LanguageScope.AllLanguages, LanguageScope.AllLanguages, kind.content(textOf.getOrElse(LanguageScope.AllLanguages, first), None)))
      else languages.map(language => LanguageMapEntry(id, language, LanguageScope.AllLanguages, kind.content(textOf.getOrElse(language, textOf.getOrElse(LanguageScope.AllLanguages, "")), None))).toSet
    draft.copy(texts = ParsedTriples(others ++ entries ++ variants))
  }

  /** The code `id` shows in `language`, or none in it for `None`. */
  def setCode(draft: WorkbookDraft, id: LanguageMapContentId, language: ProgrammingLanguage, code: Option[String]): WorkbookDraft = {
    val kept = draft.texts.entries.filterNot(entry => entry.contentId == id && entry.programmingLanguage == LanguageScope.Only(language))
    draft.copy(texts = ParsedTriples(kept ++ code.map(text => LanguageMapEntry.code(id, LanguageScope.AllLanguages, LanguageMapContent.Code(language, text)))))
  }

  // ---- sections

  /** A new section at `index`, with its id. */
  def addSection(draft: WorkbookDraft, index: Int): Either[WorkbookEditProblem, (WorkbookDraft, ElementId)] = {
    val id = draft.newId("section")
    val title = draft.textId(s"${id.text}-title")
    val section = WorkbookSection(id, WorkbookSectionMetadata(title), Nil)
    val sections = draft.workbook.sections.patch(index.max(0).min(draft.workbook.sections.size), Seq(section), 0)
    changed(withTexts(draft, Placeholders.texts(title, draft.languages.availableHumanLanguages, Placeholders.SectionTitle)),
      draft.workbook.copy(sections = sections)).map(_ -> id)
  }

  def moveSection(draft: WorkbookDraft, id: ElementId, toIndex: Int): Edit =
    draft.workbook.sections.find(_.elementId == id).toRight(WorkbookEditProblem.NoElement(id)).flatMap { section =>
      val rest = draft.workbook.sections.filterNot(_.elementId == id)
      changed(draft, draft.workbook.copy(sections = rest.patch(toIndex.max(0).min(rest.size), Seq(section), 0)))
    }

  /** The sections required and recommended before section `id`, by id. */
  def setDependencies(draft: WorkbookDraft, id: ElementId, required: Seq[ElementId], recommended: Seq[ElementId]): Edit = {
    def sections(ids: Seq[ElementId]) = draft.workbook.sections.filter(section => ids.contains(section.elementId) && section.elementId != id)

    replace(draft, id) {
      case section: WorkbookSection => section.copy(metadata = section.metadata.copy(
        sectionsRequiredBefore = sections(required), sectionsRecommendedBefore = sections(recommended)))
      case other => other
    }
  }

  // ---- elements

  /** A new element from `template` at `slot`, with its id. */
  def insert(draft: WorkbookDraft, slot: InsertionSlot, template: ElementTemplate): Either[WorkbookEditProblem, (WorkbookDraft, ElementId)] =
    WorkbookStructure.find(draft.workbook, slot.parentId).toRight(WorkbookEditProblem.NoElement(slot.parentId)).flatMap { (parent, _) =>
      if !template.allowedIn(parent) then Left(WorkbookEditProblem.NotAllowedHere)
      else {
        val (element, texts) = template.create(draft)
        val children = parent.childrenOfThisElement.patch(slot.index.max(0).min(parent.childrenOfThisElement.size), Seq(element), 0)
        replaceWith(withTexts(draft, texts), slot.parentId, WorkbookStructure.withChildren(_, children)).map(_ -> element.elementId)
      }
    }

  /** Removes the element or section `id` with everything in it; their texts stay until the download leaves out unused
    * ones ([[WorkbookArchive]]).
    */
  def remove(draft: WorkbookDraft, id: ElementId): Edit =
    if draft.workbook.sections.exists(_.elementId == id) then
      changed(draft, draft.workbook.copy(sections = draft.workbook.sections.filterNot(_.elementId == id)))
    else WorkbookStructure.find(draft.workbook, id).flatMap(_._2).toRight(WorkbookEditProblem.NoElement(id)).flatMap { parent =>
      replaceWith(draft, parent.elementId, WorkbookStructure.withChildren(_, parent.childrenOfThisElement.filterNot(_.elementId == id)))
    }

  /** Moves the element `id` by `steps` among its siblings (negative: up). */
  def move(draft: WorkbookDraft, id: ElementId, steps: Int): Edit =
    if draft.workbook.sections.exists(_.elementId == id) then
      moveSection(draft, id, draft.workbook.sections.indexWhere(_.elementId == id) + steps)
    else WorkbookStructure.find(draft.workbook, id).flatMap(_._2).toRight(WorkbookEditProblem.NoElement(id)).flatMap { parent =>
      val siblings = parent.childrenOfThisElement
      val from = siblings.indexWhere(_.elementId == id)
      val to = (from + steps).max(0).min(siblings.size - 1)
      val reordered = siblings.patch(from, Nil, 1).patch(to, Seq(siblings(from)), 0)
      replaceWith(draft, parent.elementId, WorkbookStructure.withChildren(_, reordered))
    }

  /** The element `id` changed by a setting ([[AuthoringField]]): `changedElement` must keep its id. */
  def update(draft: WorkbookDraft, changedElement: WorkbookElement): Edit =
    replace(draft, changedElement.elementId)(_ => changedElement)

  /** `changedElement` in place of its element, with the texts it adds (a new part's placeholders, [[AuthoringField.Parts]]). */
  def update(draft: WorkbookDraft, changedElement: WorkbookElement, added: Set[LanguageMapEntry]): Edit =
    update(withTexts(draft, added), changedElement)

  private def replace(draft: WorkbookDraft, id: ElementId)(change: WorkbookElement => WorkbookElement): Edit =
    Try(WorkbookStructure.replace(draft.workbook, id)(change)).toEither.left.map(WorkbookEditProblem.failed).flatten.flatMap(changed(draft, _))

  private def replaceWith(draft: WorkbookDraft, id: ElementId, change: WorkbookElement => Option[WorkbookElement]): Edit =
    WorkbookStructure.find(draft.workbook, id).toRight(WorkbookEditProblem.NoElement(id)).flatMap((element, _) =>
      change(element).toRight(WorkbookEditProblem.FixedChildren(id))).flatMap(changedElement => replace(draft, id)(_ => changedElement))

  /** The element, section or workbook `oldId` renamed to `newId`, with every reference to it. Learners' answers are
    * stored by element id: an element renamed after a workbook was used loses them.
    */
  def rename(draft: WorkbookDraft, oldId: ElementId, newId: String): Edit = {
    val id = ElementId(newId.trim)
    if id == oldId then Right(draft)
    else if !id.text.matches("[A-Za-z0-9_.-]+") then Left(WorkbookEditProblem.InvalidId)
    else if draft.usedIds.contains(id) then Left(WorkbookEditProblem.IdTaken(id))
    else Try {
      val saved = SerializedWorkbook.fromElement(draft.workbook)
      val ref = saved.elements.find(_.elementId == oldId).map(element => s"(${element.elementType}/${oldId.text})")
        .getOrElse(throw IllegalArgumentException(s"No element $oldId."))
      val newRef = ref.replace(s"/${oldId.text})", s"/${id.text})")

      def renamed(value: ujson.Value): ujson.Value = value match {
        case ujson.Str(text) if text.endsWith(ref) && text.startsWith("ElementRef") => ujson.Str(text.stripSuffix(ref) + newRef)
        case ujson.Arr(items) => ujson.Arr.from(items.map(renamed))
        case ujson.Obj(fields) => ujson.Obj.from(fields.map((key, field) => key -> renamed(field)))
        case other => other
      }

      val elements = saved.elements.map(element => WorkbookElementSerializable(
        if element.elementId == oldId then id else element.elementId, element.elementType,
        element.allConstructorFields.map((key, field) => key -> renamed(field))))
      SerializedWorkbook(if saved.rootId == oldId then id else saved.rootId, elements).toElement match {
        case workbook: Workbook => workbook
        case other => throw IllegalArgumentException(s"Not a workbook: ${other.elementId}")
      }
    }.toEither.left.map(WorkbookEditProblem.failed).flatMap(changed(draft, _))
  }
}
