package it.evadid.workbook.content

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.vm.conversion.intrinsics.TurtleIntrinsics
import it.evadid.vm.state.ProgrammingStateTextBased
import it.evadid.workbook.abstractions.{InteractionEditorLabel, WorkbookElement, WorkbookLabel}
import it.evadid.workbook.elements.display.{LabeledWorkbookElement, MailSortingSolution}
import munit.FunSuite
import it.evadid.workbook.elements.structure.{ExerciseContainer, ExerciseGroup, ExerciseSelection, LevelVariants, Workbook}
import it.evadid.workbook.serialization.WorkbookElementFactory
import it.evadid.workbook.session.AllWorkbookInfo
import upickle.default.*
import it.evadid.vm.state.ProgrammingStateTextBased
import it.evadid.core.util.io.TestFiles
import it.evadid.workbook.support.LanguageMapUsage
import it.evadid.vm.conversion.{Consequence, ProgrammingStateConverter}
import it.evadid.workbook.interactions.programming.ProgrammingExercise

class WorkbookDefinitionsSpec extends FunSuite {
  private val factories = WorkbookRegister.pages

  private val languageMaps = "resources/languageMaps/eva"

  /** Each language map's directory by the map's id as a [[it.evadid.core.datastructures.language.LanguageMapContentId]]
    * writes it (lowercase).
    */
  private lazy val mapDirectories: Map[String, String] = TestFiles.list(languageMaps).map(name => name.toLowerCase -> name).toMap

  /** The keys of a map's German and language-independent entries, lowercase like a content id. */
  private def germanOrUniversal(directory: String): Set[String] =
    List("de", "universal").map(language => s"$languageMaps/$directory/map-$language.json").filter(TestFiles.exists)
      .flatMap(file => ujson.read(TestFiles.read(file)).obj.keySet.map(_.toLowerCase)).toSet

  test("catalogue identifiers are unique") {
    val entries = DigitalWorkbookCatalog.entries
    assertEquals(entries.map(_.id).distinct.size, entries.size)
  }

  test("every editor page has a card in the catalogue") {
    val targets = DigitalWorkbookCatalog.entries.map(_.target).toSet
    assertEquals(SiteEditor.values.toSeq.filterNot(editor => targets(DigitalWorkbookCatalog.Target.Page(SiteRoute.Editor(editor)))), Nil)
  }

  /** Programs typed in another language than their workbook's whose conversion the editor asks about: a signature without
    * its result type, a whole number where a decimal is meant.
    */
  private val asking = Set("embroidery-condition-example", "monks-k4")

  /** The Python texts a definition holds, in any of its fields. */
  private def pythonTexts(value: Any): Seq[String] = value match {
    case state: ProgrammingStateTextBased => state.modules.filter(_.format.kind.language == AppLanguage.Python).map(_.text)
    case values: Iterable[?] => values.toSeq.flatMap(pythonTexts)
    case fields: Product => fields.productIterator.toSeq.flatMap(pythonTexts)
    case _ => Nil
  }

  factories.foreach { (name, factory) =>
    test(s"$name workbook's Python programs call the turtle's commands by its module, which they import") {
      val call = raw"(?<![\w.])(turtle\.)?([a-z_]+)\(".r
      val definition = raw"def ([a-z_]+)\(".r
      val misspelt = pythonTexts(factory().createWorkbook).flatMap { text =>
        val own = definition.findAllMatchIn(text).map(_.group(1)).toSet
        def commands(line: String) = call.findAllMatchIn(line).filter(found => found.group(1) != null || !own(found.group(2)))
          .filter(found => TurtleIntrinsics.named(found.group(2)).nonEmpty).map(_.group(1) != null).toSeq
        val lines = text.linesIterator.toSeq
        val bare = lines.filter(commands(_).contains(false))
        if bare.isEmpty && lines.exists(commands(_).contains(true)) && !lines.contains("import turtle") then Seq(s"no `import turtle` in:\n$text") else bare
      }
      assertEquals(misspelt, Nil)
    }
  }

  factories.foreach { (name, factory) =>
    test(s"$name workbook: everything in a section stands in a box") {
      def loose(elements: Seq[WorkbookElement]): Seq[WorkbookElement] = elements.flatMap {
        case _: (ExerciseContainer | ExerciseSelection | LabeledWorkbookElement[?]) => Nil
        case group: (ExerciseGroup | LevelVariants) => loose(group.childrenOfThisElement)
        case element => Seq(element)
      }
      assertEquals(factory().createWorkbook.sections.flatMap(section => loose(section.sectionContent)).map(_.elementId), Nil,
        "docs/lookandfeel/workbook-boxes.md")
    }

    test(s"$name workbook's mail-sorting solutions each find their mailbox") {
      val workbook = factory().createWorkbook
      val unresolved = workbook.allChildrenFullSubtree.collect { case solution: MailSortingSolution if solution.mailboxIn(workbook).isEmpty => solution.elementId }
      assertEquals(unresolved, Nil, workbook.workbookId)
    }

    test(s"$name workbook definition has unique IDs and round-trips every format, re-serializing to identical JSON") {
      val workbook = factory().createWorkbook
      val ids = workbook.allChildrenFullSubtree.map(_.elementId)
      assert(ids.nonEmpty, workbook.workbookId)
      assertEquals(ids.distinct.size, ids.size, workbook.workbookId)
      // Answers are stored under these keys within the workbook; a duplicate would merge two exercises' answers.
      val storageKeys = workbook.allInteractionsInThisInstance.map(_.keyForSerialization)
      assertEquals(storageKeys.diff(storageKeys.distinct), Nil, workbook.workbookId)
      val json = write[Workbook](workbook)
      assertEquals(read[Workbook](json), workbook, workbook.workbookId)
      assertEquals(write[Workbook](read[Workbook](json)), json, "a stored definition is stable when saved again")
      assertEquals(readBinary[Workbook](writeBinary[Workbook](workbook)), workbook, workbook.workbookId)
      for serializer <- List(WorkbookElementFactory.serializerRefBasedJson, WorkbookElementFactory.serializerConstructorLike) do
        assertEquals(serializer.deserialize(serializer.serialize(workbook)), workbook, workbook.workbookId)
    }

    // Workbooks hold their programs as written, unread (`ProgrammingStateTextBased.single`); typed text is read
    // (`fromRaw`). A program that reading would change, or cannot read, would differ from the same program typed.
    test(s"$name workbook's written programs are the programs they would be read as") {
      def programs(json: ujson.Value): Seq[ProgrammingStateTextBased] = json match {
        case ujson.Obj(fields) if fields.contains("modules") && fields.contains("dependencies") => Seq(read[ProgrammingStateTextBased](json))
        case ujson.Obj(fields) => fields.values.toSeq.flatMap(programs)
        case ujson.Arr(items) => items.toSeq.flatMap(programs)
        case _ => Nil
      }
      for
        program <- programs(writeJs[Workbook](factory().createWorkbook)).distinct
        module <- program.singleModules
      do assertEquals(ProgrammingStateTextBased.readModule(module.text, module.associatedLanguage, program.availableDependencies), module)
    }

    // Starting programs stay as written; the editor converts them to the workbook's language when it opens, silently only
    // where that changes nothing.
    test(s"$name workbook's starting programs open in its programming language without a question") {
      val workbook = factory().createWorkbook
      val asked = for
        language <- workbook.metadata.languages.defaultProgrammingLanguage.toSeq
        exercise <- workbook.allChildrenFullSubtree.collect { case exercise: ProgrammingExercise => exercise }
        if exercise.editorConfig.allowedLanguages.contains(language) && exercise.initProgram.associatedLanguage != language
        consequence = ProgrammingStateConverter.conversionAnalysis(exercise.initProgram, Seq(language)).targets(language)
        if consequence != Consequence.Unchanged && !asking(exercise.elementId.text)
      yield s"${exercise.elementId.text}: $consequence"
      assertEquals(asked, Nil)
    }

    test(s"$name workbook names only language-map entries that exist in German or for all languages") {
      val workbook = factory().createWorkbook
      val named = LanguageMapUsage.ids(workbook).distinct
      // The page loads the workbook's maps with those every page shows, before all others.
      val everyPage = Set(WorkbookLabel.languageMapId, InteractionEditorLabel.languageMapId, "login").map(_.toLowerCase)
      assertEquals(workbook.languageMapIds -- everyPage, named.map(_.languageMapId).toSet -- everyPage)
      val keys = named.map(_.languageMapId).distinct.map(map => map -> mapDirectories.get(map).fold(Set.empty[String])(germanOrUniversal)).toMap
      assertEquals(named.filterNot(id => keys(id.languageMapId).contains(id.entryKey)).map(_.toString), Nil)
    }

    test(s"$name workbook info keeps its active section, which belongs to the restored workbook") {
      val info = factory().createEverything
      val restored = read[AllWorkbookInfo](write(info))
      assertEquals(restored, info)
      restored.config.activeSection.foreach(section => assert(restored.loadedWorkbook.sections.contains(section), section.elementId))
    }
  }
}
