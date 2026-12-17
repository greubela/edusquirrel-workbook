package it.evadid.vm.conversion

import it.evadid.vm.conversion.layer.*

import it.evadid.core.datastructures.language.AppLanguage
import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.core.datastructures.uml.{UmlClass, UmlClassDiagram}
import it.evadid.vm.conversion.dependencies.LibraryStub
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.code.defining.BeDependency
import it.evadid.vm.conversion.dependencies.KnownDependencies
import it.evadid.vm.conversion.binding.ParsedProgramBuilder
import it.evadid.vm.conversion.project.{ModuleId, SourceKind, TextBasedProgramModule, RawProgram}
import it.evadid.vm.conversion.layer.PipelineSteps.{pattern, step}
import it.evadid.vm.conversion.javacode.JavaFrontend
import it.evadid.vm.conversion.layer.{LanguageFrontend, SourceProgram, TextFrontend}
import it.evadid.vm.conversion.layer.Phase.{Normalized, Parsed}
import it.evadid.vm.conversion.neutral.{NeutralPatterns, NeutralProgram, NeutralStatement, NeutralType}
import it.evadid.vm.conversion.pythoncode.PythonFrontend
import it.evadid.vm.conversion.snapcode.{SnapFrontend, SnapProgram}
import it.evadid.vm.conversion.views.{CodeCompletion, JavaUmlClasses, JavaUmlDiagram, LayoutFreeProgram, MemberAccess, MemberCompletion, PythonUmlClasses, PythonUmlDiagram}
import it.evadid.workbook.interactions.programming.state.{ProgrammingStateBeExpression, ProgrammingStateTextBased}
import it.evadid.vm.code.errors.{BeExpressionUnparsable, BeExpressionUnsupported}

/** Module 7: the routes, assembled in one place from the language frontends' layer steps
  * ([[it.evadid.vm.conversion.layer.LanguageFrontend]]) and the language-independent steps after them. The layers'
  * order is fixed here ([[TextReading.toNeutral]], [[snapFromParsed]]); a frontend only supplies its steps. Raw Java to the shared tree:
  *
  * {{{
  * rawToBe
  * // = each language's modules: per module parse andThen local (kept per module text), then the language's
  * //   whole-program stage (resolving: per module with the program's facts, then joined); merged;
  * //   neutralReading on each part; bound by each part's language with the program's dependencies
  * }}}
  *
  * Each text frontend has one reading ([[TextReading]]: [[java]], [[python]]), which keeps each module's module-local
  * layers per module text and reads its texts as written; the parsers keep their trees per text
  * ([[it.evadid.vm.conversion.javacode.JavaProgramParser.parseModuleStep]]). A program of one text language reaches its
  * reading through one dispatch ([[textModules]]), a text by its language ([[textReading]]). A program's reading is kept
  * per program ([[rawToBe]]), a Snap project's per document and meta information ([[snapDocumentToBe]]); both bind by
  * one step ([[bind]]).
  */
private[conversion] object Pipelines {
  private val bindInfo = PipelineStepInfo("bind", PipelineLayer.BeExpression, "Bind the program to the shared tree", "Das Programm an den gemeinsamen Baum binden", "Lier le programme à l’arbre commun")

  /** A read text and the declarations its syntax tree holds, which the class diagram steps draw. */
  final case class Declared(source: String, declarations: ProgramDeclarations)

  /** Each module's definitions with their paths ([[StructurePath.definitions]]), and the module's kind. */
  type ModuleDefinitions = Map[ModuleId, (SourceKind, Vector[StructurePath.Defined])]

  /** A text frontend's routes with their per-layer caches, keyed by the text the layer was read from: reading to the
    * neutral layer, and reading as written (the Parsed layer, no rewrites: [[parsed]], [[declarations]], [[sourceView]],
    * [[umlDiagram]], [[definitionPaths]]). The text languages differ only in their frontend and in what is their own:
    * how their Parsed program is held (`asParsed`) and how their declarations become UML boxes, per text (`umlClasses`),
    * per library stub (`libraryBoxes`, [[libraryClasses]]) and per state ([[stateDiagram]]).
    */
  final class TextReading[F <: TextFrontend & Singleton, U](val frontend: F, umlClasses: SyncPipeline[Declared, U],
      libraryBoxes: (U, LibraryStub) => Vector[UmlClass], val stateDiagram: ProgrammingStateTextBased => UmlClassDiagram)(
      asParsed: SourceProgram[frontend.Node[Parsed]] => ParsedProgram)(using Declarations[frontend.Node[Parsed]], Scopes[frontend.Node[Parsed]]) {
    private val name = frontend.language.name
    private val id = name.toLowerCase

    /** The Normalized layer of a read program, kept per text. */
    val normalize: SyncPipeline[SourceProgram[frontend.Node[Parsed]], SourceProgram[frontend.Node[Normalized]]] =
      frontend.normalize.cachedBy(_.texts, Some(32))

    /** A module read alone through its module-local steps ([[TextFrontend.local]]), kept per module: editing one module
      * of a program reads only that module again.
      */
    val local: SyncPipeline[TextBasedProgramModule, SourceProgram[frontend.Node[frontend.LocalPhase]]] =
      frontend.parse.andThen(frontend.local).adaptedFrom[TextBasedProgramModule](Vector(_)).cachedBy(identity, Some(128))

    /** A text at the Normalized layer. */
    val normalized: SyncPipeline[Vector[TextBasedProgramModule], SourceProgram[frontend.Node[Normalized]]] = frontend.parse.andThen(normalize)

    /** Modules as their neutral program: each module's module-local steps ([[local]]), then the language's whole-program
      * stage ([[TextFrontend.resolving]]), which reruns per module only where what the program's modules declare changed.
      */
    val toNeutral: SyncPipeline[Vector[TextBasedProgramModule], NeutralProgram] = Pipeline.each(local).andThen(frontend.resolving)

    /** A text as its layout-free Normalized program: two texts are the same program when these are equal; round trips
      * compare them.
      */
    val comparable: SyncPipeline[Vector[TextBasedProgramModule], LayoutFreeProgram] = normalized.andThen(step(s"$id-comparable", PipelineLayer.Normalized, s"Compare $name",
      s"$name vergleichen", s"Comparer $name")((read: SourceProgram[frontend.Node[Normalized]]) => LayoutFreeProgram.of(read.program, read.texts)))

    /** Layer 1: modules as written, the frontend's parse step (each module's tree is kept per text). */
    val parsed: SyncPipeline[Vector[TextBasedProgramModule], ParsedProgram] = frontend.parse.map(asParsed)

    /** The declarations of a read text as written (its first module's), which the structure editors and class diagrams
      * show; kept per text.
      */
    val declarations: SyncPipeline[SourceProgram[frontend.Node[Parsed]], Declared] = step(s"$id-declarations", PipelineLayer.Parsed,
      s"Read the $name declarations", s"$name-Deklarationen lesen", s"Lire les déclarations $name") { (read: SourceProgram[frontend.Node[Parsed]]) =>
      val tree = read.program.children.head
      Declared(read.textOf(tree), Declarations.of(read.textOf(tree), tree))
    }.cachedBy(_.texts, Some(64))

    /** A text as editors read it: its Parsed layer as a program's only module ([[SourceView]]), then its declarations,
      * read when asked; kept per text.
      */
    val sourceView: SyncPipeline[String, SourceView] = {
      val viewing = frontend.parse.andThen(step(s"$id-source-view", PipelineLayer.Parsed, s"View the $name text as written",
        s"Den $name-Text wie geschrieben ansehen", s"Afficher le texte $name tel qu’il est écrit")((read: SourceProgram[frontend.Node[Parsed]]) =>
        SourceView(asParsed(read), declarations(read).orThrow.declarations))).adaptedFrom(frontend.single)
      new SyncPipeline[String, SourceView] {
        override val steps: Vector[PipelineStepInfo] = viewing.steps ++ declarations.steps

        override def apply(text: String): PipelineResult[SourceView] = viewing(text)
      }.cachedBy(identity, Some(64))
    }

    /** A text's declarations as UML boxes, read as written. */
    val umlDiagram: SyncPipeline[String, U] = frontend.parse.andThen(declarations).andThen(umlClasses).adaptedFrom(frontend.single)

    /** The boxes of a library's API stub in this language, read as written ([[umlDiagram]]); none if it does not read. */
    def libraryClasses(stub: LibraryStub): Vector[UmlClass] = umlDiagram(stub.text).toOption.toVector.flatMap(libraryBoxes(_, stub))

    /** Every definition of each module with its path, as the module's view of its text names them
      * ([[SourceView.definitions]], [[SourceView.moduleCodeDefinitions]] where it holds module code), and the module's
      * kind.
      */
    val definitionPaths: SyncPipeline[Vector[TextBasedProgramModule], ModuleDefinitions] = new SyncPipeline[Vector[TextBasedProgramModule], ModuleDefinitions] {
      override val steps: Vector[PipelineStepInfo] = sourceView.steps

      override def apply(modules: Vector[TextBasedProgramModule]): PipelineResult[ModuleDefinitions] =
        modules.foldLeft[PipelineResult[ModuleDefinitions]](PipelineResult.Succeeded(Map.empty)) { (done, module) =>
          Pipeline.continue(done)(sofar => sourceView(module.text).map(view => sofar.updated(module.id,
            module.format.kind -> (if module.format.kind.holdsModuleCode then view.moduleCodeDefinitions else view.definitions))))
        }
    }

    /** How the language's texts read at a place: their locals, declared types and objects' names. */
    val scopes: Scopes[frontend.Node[Parsed]] = summon[Scopes[frontend.Node[Parsed]]]

    private val scopeInfo = PipelineStepInfo(s"$id-scope", PipelineLayer.Parsed, s"Find the $name locals in scope",
      s"Die $name-Variablen im Gültigkeitsbereich finden", s"Trouver les variables locales $name visibles")

    /** The locals in scope at an offset of a text as written, innermost last, with their declared types
      * ([[Scopes.locals]]), from the text's Parsed layer.
      */
    val scope: SyncPipeline[(String, Int), Vector[(String, Option[NeutralType])]] = new SyncPipeline[(String, Int), Vector[(String, Option[NeutralType])]] {
      override val steps: Vector[PipelineStepInfo] = frontend.parse.steps :+ scopeInfo

      override def apply(input: (String, Int)): PipelineResult[Vector[(String, Option[NeutralType])]] = {
        val (text, offset) = input
        frontend.parse(frontend.single(text)).map { read =>
          val tree = read.program.children.head
          scopes.locals(read.textOf(tree), tree, offset)
        }
      }
    }

    private val formatInfo = PipelineStepInfo(s"$id-format", PipelineLayer.Raw, s"Format $name", s"$name formatieren", s"Formater $name")

    /** A module's text with only the whitespace between its tokens laid out in the language's style
      * ([[TextFrontend.laidOut]]): within the definition at a path ([[definitionPaths]]), whose first line stays where it
      * is, or all of it for [[StructurePath.program]]; line endings as `\n`. Kept per input. It fails where the text
      * cannot be read there or would not keep its tokens and read as the same program as written.
      */
    val formatting: SyncPipeline[(TextBasedProgramModule, StructurePath), String] = new SyncPipeline[(TextBasedProgramModule, StructurePath), String] {
      override val steps: Vector[PipelineStepInfo] = (definitionPaths.steps ++ frontend.parse.steps).distinct :+ formatInfo

      override def apply(input: (TextBasedProgramModule, StructurePath)): PipelineResult[String] = {
        val (written, at) = input
        val module = written.copy(text = SourceText.withNormalizedLineEndings(written.text))

        def read(text: String) = frontend.parse(Vector(module.copy(text = text)))

        def failed(english: String, german: String, french: String) = PipelineResult.Failed(formatInfo, PipelineDiagnostic(PipelineMessage(english, german, french)))

        def same(before: SourceProgram[frontend.Node[Parsed]], after: SourceProgram[frontend.Node[Parsed]], text: String) =
          SourceLayout.sameTokens(SourceLayout.Tokens(module.text, frontend.tokens(module.text)), SourceLayout.Tokens(text, frontend.tokens(text))) &&
            LayoutFreeProgram.of(before.program, before.texts).withoutWhitespace == LayoutFreeProgram.of(after.program, after.texts).withoutWhitespace

        def laidOut(within: Option[SourceSpan]) = Pipeline.continue(read(module.text)) { before =>
          val tree = before.program.children.head
          val unreadable = tree.subtree.exists {
            case node: UnparsableAstElement => within.forall(span => node.span.start < span.end && span.start < node.span.end)
            case _ => false
          }
          if unreadable then failed("Only readable code can be formatted.", "Nur lesbarer Code kann formatiert werden.", "Seul du code lisible peut être formaté.")
          else frontend.laidOut(module.text, tree, within).fold(failed("The indentation cannot be read as blocks.",
            "Die Einrückung lässt sich nicht als Blöcke lesen.", "L’indentation ne peut pas être lue comme des blocs.")) { text =>
            Pipeline.continue(read(text))(after =>
              if same(before, after, text) then PipelineResult.Succeeded(text)
              else failed("Formatting would change the program, so it is left as written.",
                "Das Formatieren würde das Programm ändern, daher bleibt es, wie es ist.", "Le formatage modifierait le programme, il reste donc tel qu’il est écrit."))
          }
        }

        if at.isProgram then laidOut(None)
        else Pipeline.continue(definitionPaths(Vector(module)))(found =>
          found.get(module.id).flatMap(_._2.find(_.path == at)).fold(failed("The module has no such definition.",
            "Das Modul hat keine solche Definition.", "Le module n’a pas de telle définition."))(defined => laidOut(Some(defined.span))))
      }
    }.cached(Some(32))
  }

  val java: TextReading[JavaFrontend.type, UmlClassDiagram] =
    TextReading(JavaFrontend, JavaUmlClasses.step, (diagram, _) => diagram.classes.toVector, JavaUmlDiagram(_))(ParsedProgram.Java(_))
  /** A Python stub is one module, drawn as the box of its module name. */
  val python: TextReading[PythonFrontend.type, PythonUmlClasses.PythonUml] =
    TextReading(PythonFrontend, PythonUmlClasses.step, (read, stub) => stub.module.toVector.map(module =>
      PythonUmlClasses.named(read.module, BeEntityName.fromCodeString(module), "")), PythonUmlDiagram(_))(ParsedProgram.Python(_))

  /** The readings of the text frontends, one each: the one table texts and programs of a text language are read by. */
  val textReadings: Vector[TextReading[?, ?]] = Vector(java, python)

  /** The languages of the text frontends, in [[textReadings]]' order: those a text-based state's modules are written in. */
  val textLanguages: Vector[ProgrammingLanguage] = textReadings.map(_.frontend.language)

  /** The kinds the text frontends read: those a text-based state's modules have. */
  val textKinds: Set[SourceKind] = textReadings.flatMap(_.frontend.kinds).toSet

  /** The reading of texts in `language`, if it is a text language. */
  def textReading(language: ProgrammingLanguage): Option[TextReading[?, ?]] = textReadings.find(_.frontend.language == language)

  private val completionInfo = PipelineStepInfo("member-completion", PipelineLayer.Parsed, "List the names that can be written at the cursor",
    "Die Namen auflisten, die an der Schreibmarke geschrieben werden können", "Lister les noms qui peuvent être écrits au curseur")

  /** The names that can be written at an offset of a module of a text-based state, read as written
    * ([[MemberCompletion]]): after a receiver and a dot its members, elsewhere the names in scope and the language's
    * keywords ([[MemberCompletion.names]]); from the module's view and its locals there by its reading
    * ([[TextReading.sourceView]], [[TextReading.scope]]), the views of the program's modules by theirs, and those of the
    * libraries' API stubs in the module's language ([[KnownDependencies.api]]). None within a comment, a literal or a
    * number.
    */
  val completions: SyncPipeline[(ProgrammingStateTextBased, ModuleId, Int), Vector[CodeCompletion]] =
    new SyncPipeline[(ProgrammingStateTextBased, ModuleId, Int), Vector[CodeCompletion]] {
      override val steps: Vector[PipelineStepInfo] = textReadings.flatMap(reading => reading.sourceView.steps ++ reading.scope.steps).distinct :+ completionInfo

      override def apply(input: (ProgrammingStateTextBased, ModuleId, Int)): PipelineResult[Vector[CodeCompletion]] = {
        val (state, id, offset) = input

        def reach(reading: TextReading[?, ?], text: String): Option[MemberCompletion.Reach] = reading.sourceView(text).toOption
          .map(view => MemberCompletion.Reach(reading.frontend.language, view.declarations, reading.scopes))

        state.modules.find(_.id == id).flatMap(module => textReading(module.format.kind.language).map(module -> _)) match {
          case None => PipelineResult.Failed(completionInfo, PipelineDiagnostic(PipelineMessage("The program has no such text module.",
            "Das Programm hat kein solches Textmodul.", "Le programme n’a pas de tel module texte.")))
          case Some((module, reading)) =>
            val at = offset.max(0).min(module.text.length)
            val before = module.text.substring(0, at)
            val access = MemberAccess.of(SourceLayout.Tokens(before, reading.frontend.tokens(before)))
            if access.isEmpty && !MemberAccess.writesName(SourceLayout.Tokens(module.text, reading.frontend.tokens(module.text)), at) then PipelineResult.Succeeded(Vector.empty[CodeCompletion])
            else Pipeline.continue(reading.sourceView(module.text))(view => Pipeline.continue(reading.scope((module.text, at))) { locals =>
              val language = reading.frontend.language

              def stubs(dependencies: Iterable[BeDependency]) = dependencies.toVector.flatMap(KnownDependencies.api(_, language))
                .flatMap(stub => reach(reading, stub.text).map(stub.module -> _))

              val libraries = stubs(state.availableDependencies)
              val place = MemberCompletion.Place(
                MemberCompletion.Reach(language, view.declarations, reading.scopes), at, locals,
                state.modules.flatMap(other => textReading(other.format.kind.language).flatMap(reach(_, other.text))),
                libraries.map(_._2), libraries.collect { case (Some(name), library) => name -> library }.toMap,
                access.fold(stubs(KnownDependencies.all.filterNot(state.availableDependencies)))(_ => Vector.empty))
              PipelineResult.Succeeded(access.fold(MemberCompletion.names(place))(MemberCompletion(_, place)))
            })
        }
      }
    }

  /** Modules 5–6, the language-independent layer: the shared patterns. */
  val neutralReading: SyncPipeline[NeutralProgram, NeutralProgram] =
    NeutralPatterns.all.map(pattern(PipelineLayer.LanguageIndependent)).reduce(_.andThen(_))

  /** A program at the language-independent layer: each language's part, in the order the languages first appear, and
    * the program's dependencies. The parts share one node family; binding keeps each part's language.
    */
  final case class NeutralRead(parts: Vector[(ProgrammingLanguage, NeutralProgram)], dependencies: Set[BeDependency]) {
    def languages: Vector[ProgrammingLanguage] = parts.map(_._1)

    /** The merged program. */
    def program: NeutralProgram = NeutralProgram(parts.flatMap(_._2.statements))
  }

  /** Layer 5's one binding, of a program's modules ([[rawToBe]]) and of a Snap project ([[snapToBe]]): the parts of a
    * program after the language-independent reading bound with the program's dependencies, which its library calls bind
    * to, part by part in one context, each by its language's builder ([[ParsedProgramBuilder.bindParts]]). The result has where the bound parts come from, the source functions and the
    * libraries the program calls ([[ReadProgram.calledLibraries]]).
    */
  private val bind: SyncPipeline[NeutralRead, ReadProgram] = Pipeline.syncFromFunction(bindInfo)((read: NeutralRead) => read.parts match {
    case Vector() => StepResult.Failed(PipelineDiagnostic(PipelineMessage("The program has no modules.", "Das Programm hat keine Module.", "Le programme n’a pas de modules.")))
    case parts =>
      val program = ParsedProgramBuilder.bindParts(parts.map((language, program) => ParsedProgramBuilder(language) -> program),
        read.dependencies, readsSnap = parts.exists(_._1 == AppLanguage.SnapLanguage)).bound
      // A call that nothing defines is kept as written; converting keeps it, but no language can run it. Unsupported or
      // unreadable code, which converting refuses with its own reason, may be what defines it.
      val incomplete = program.program.subtree.exists {
        case _: BeExpressionUnsupported | _: BeExpressionUnparsable => true
        case _ => false
      }
      StepResult.Succeeded(ReadProgram(ProgrammingStateBeExpression.of(program.program, read.dependencies), Vector.empty,
        program.sourceOrigins, program.sourceFunctions, KnownDependencies.calledIn(program.program).toSet ++ program.missingLibraries),
        program.patternReports ++ program.undefinedFunctions.filterNot(_ => incomplete).map(name => PipelineDiagnostic(PipelineMessage(
          s"The program calls $name, which neither it nor its libraries define: the call is kept as written.",
          s"Das Programm ruft $name auf, das weder es selbst noch seine Bibliotheken definieren: Der Aufruf bleibt, wie er geschrieben ist.", s"Le programme appelle $name, que ni lui ni ses bibliothèques ne définissent : l’appel reste tel qu’il est écrit."))))
  })

  /** Layer 5 of a program at the language-independent layer, the one route after the merge ([[rawToBe]]) and after
    * Snap's lowering ([[snapToBe]]): each part through the language-independent reading ([[neutralReading]], part by
    * part, as it rewrites node by node), then [[bind]].
    */
  private val bound: SyncPipeline[NeutralRead, ReadProgram] = new SyncPipeline[NeutralRead, NeutralRead] {
    override val steps: Vector[PipelineStepInfo] = neutralReading.steps

    override def apply(read: NeutralRead): PipelineResult[NeutralRead] =
      read.parts.foldLeft[PipelineResult[NeutralRead]](PipelineResult.Succeeded(read.copy(parts = Vector.empty))) { case (done, (language, part)) =>
        Pipeline.continue(done)(sofar => Pipeline.continue(neutralReading(part))(program =>
          PipelineResult.Succeeded(sofar.copy(parts = sofar.parts :+ (language -> program)))))
      }
  }.andThen(bind)

  /** `reading` with the patterns its steps applied recorded in its result ([[ReadProgram.appliedPatterns]]). */
  private def recordingPatterns[I](reading: SyncPipeline[I, ReadProgram]): SyncPipeline[I, ReadProgram] = new SyncPipeline[I, ReadProgram] {
    override val steps: Vector[PipelineStepInfo] = reading.steps

    override def apply(input: I): PipelineResult[ReadProgram] = reading(input) match {
      case PipelineResult.Succeeded(read, warnings) => PipelineResult.Succeeded(read.copy(appliedPatterns = AppliedPattern.from(warnings)), warnings)
      case failed: PipelineResult.Failed => failed
    }
  }

  /** Snap's reading from its Parsed layer to the neutral program, one document at once (Normalized, Adjusted, lowered),
    * as [[TextReading.toNeutral]] is Java's and Python's: a program's Snap module ([[readings]]) and a Snap project
    * ([[snapToBe]]) are read by it.
    */
  val snapFromParsed: SyncPipeline[SnapProgram[Parsed], NeutralProgram] = SnapFrontend.normalize.andThen(SnapFrontend.adjust).andThen(SnapFrontend.lower)

  /** A read Snap program bound to the shared tree: Snap's reading ([[snapFromParsed]]) as the program's one part, then
    * [[bound]] with the dependencies of its meta information, as [[rawToBe]] reads a program's Snap module.
    */
  val snapToBe: SyncPipeline[SnapProgram[Parsed], ReadProgram] = recordingPatterns(new SyncPipeline[SnapProgram[Parsed], ReadProgram] {
    override val steps: Vector[PipelineStepInfo] = snapFromParsed.steps ++ bound.steps

    override def apply(program: SnapProgram[Parsed]): PipelineResult[ReadProgram] = Pipeline.continue(snapFromParsed(program))(neutral =>
      bound(NeutralRead(Vector(AppLanguage.SnapLanguage -> neutral), program.meta.availableDependencies)))
  })

  /** A Snap document with its meta information read to the shared tree: Snap's parse step, then [[snapToBe]]; kept per
    * document and meta information, so per Snap state.
    */
  val snapDocumentToBe: SyncPipeline[SnapFrontend.Input, ReadProgram] = SnapFrontend.parse.andThen(snapToBe).cached(Some(32))

  /** The patterns reading `language` may apply, per layer in pipeline order: its frontend's, then the shared ones of the
    * language-independent layer ([[neutralReading]]), each layer's in the order they apply.
    */
  def readingPatterns(language: ProgrammingLanguage): Vector[LayerPatterns] =
    LayerPatterns.joined(readings.map(_._1).filter(_.language == language).flatMap(_.patterns) :+ NeutralPatterns.patterns :+
      LayerPatterns(PipelineLayer.BeExpression, ParsedProgramBuilder.patterns(language)))

  /** The frontends that read a program's modules, each with its route to the neutral layer. */
  private val readings: Vector[(LanguageFrontend, SyncPipeline[Vector[TextBasedProgramModule], NeutralProgram])] =
    textReadings.map(reading => reading.frontend -> reading.toNeutral) :+ (SnapFrontend -> SnapFrontend.fromModules.andThen(snapFromParsed))

  private val mergeInfo = PipelineStepInfo("neutral-merge", PipelineLayer.LanguageIndependent, "Merge the modules", "Die Module zusammenführen", "Fusionner les modules")

  /** Layer 4: a program's modules, each language's modules read by its frontend (module-local steps kept per module,
    * the language's whole-program stage after them), merged into one neutral program, the languages in the order they first
    * appear, those whose part only defines first ([[definitionsOnly]]). A module of a kind no frontend reads fails. Only [[rawToBe]] reads it, which keeps its result.
    */
  private val rawToNeutral: SyncPipeline[RawProgram, NeutralRead] = new SyncPipeline[RawProgram, NeutralRead] {
    override val steps: Vector[PipelineStepInfo] = readings.flatMap(_._2.steps) :+ mergeInfo

    override def apply(raw: RawProgram): PipelineResult[NeutralRead] = {
      val reader = raw.modules.map(module => readings.indexWhere(_._1.kinds(module.format.kind)))
      val groups = raw.modules.zip(reader).groupMap(_._2)(_._1)
      groups.get(-1) match {
        case Some(unread) => PipelineResult.Failed(mergeInfo, PipelineDiagnostic(PipelineMessage(
          s"No reader reads ${unread.map(_.format.kind.persistedName).distinct.mkString(", ")} modules.",
          s"Kein Leser liest Module der Art ${unread.map(_.format.kind.persistedName).distinct.mkString(", ")}.", s"Aucun lecteur ne lit les modules ${unread.map(_.format.kind.persistedName).distinct.mkString(", ")}.")))
        case None =>
          reader.distinct.foldLeft[PipelineResult[NeutralRead]](PipelineResult.Succeeded(NeutralRead(Vector.empty, raw.dependencies))) { (done, index) =>
            Pipeline.continue(done)(read => Pipeline.continue(readings(index)._2(groups(index)))(program =>
              PipelineResult.Succeeded(read.copy(parts = read.parts :+ (readings(index)._1.language -> program)))))
          }.map(read => read.copy(parts = read.parts.sortBy((_, part) => !definitionsOnly(part))))
      }
    }
  }

  /** Whether a language's part only defines (classes, functions, comments): such a part is read first, as the modules a
    * program imports, so a part's startup code may call what a later language's modules define (a Java `main` calling a
    * Python function).
    */
  private def definitionsOnly(part: NeutralProgram): Boolean = part.statements.forall {
    case _: NeutralStatement.FunctionDef | _: NeutralStatement.ClassDef | _: NeutralStatement.Comment | NeutralStatement.Pass => true
    case _ => false
  }

  /** Layer 5: a program read and merged ([[rawToNeutral]]), then [[bound]] with the program's dependencies. The result
    * lists the patterns reading applied and the libraries the program calls ([[ReadProgram.calledLibraries]]); kept per
    * program.
    */
  val rawToBe: SyncPipeline[RawProgram, ReadProgram] = recordingPatterns(rawToNeutral.andThen(bound)).cached(Some(32))

  private val textInfo = PipelineStepInfo("text-modules", PipelineLayer.Raw, "Take the text modules", "Die Textmodule nehmen", "Prendre les modules texte")

  /** The reading of a program in one text language with its modules, or why it is not one. */
  private def textModules(raw: RawProgram): StepResult[(TextReading[?, ?], Vector[TextBasedProgramModule])] =
    textReadings.find(reading => raw.modules.nonEmpty && raw.modules.forall(module => reading.frontend.kinds(module.format.kind)))
      .fold(StepResult.Failed(PipelineDiagnostic(PipelineMessage("Only programs of Java or Python modules of one language have a text layer.",
        "Nur Programme aus Java- oder Python-Modulen einer Sprache haben eine Textebene.", "Seuls les programmes de modules Java ou Python d’un même langage ont une couche texte."))))(reading => StepResult.Succeeded(reading -> raw.modules))

  /** A program of one text language read by its reading's `route` ([[textModules]] picks the reading), listing every
    * reading's steps.
    */
  private def byTextReading[O](route: TextReading[?, ?] => SyncPipeline[Vector[TextBasedProgramModule], O]): SyncPipeline[RawProgram, O] =
    new SyncPipeline[RawProgram, O] {
      override val steps: Vector[PipelineStepInfo] = textInfo +: textReadings.flatMap(reading => route(reading).steps).distinct

      override def apply(raw: RawProgram): PipelineResult[O] =
        Pipeline.continue(PipelineResult.of(textInfo, textModules(raw)))((reading, modules) => route(reading)(modules))
    }

  /** Layer 1: a program of one text language as written ([[TextReading.parsed]]: each module's tree is cached by its
    * text), so states and the routes after it ([[TextReading.local]]) share the trees.
    */
  val parse: SyncPipeline[RawProgram, ParsedProgram] = byTextReading(_.parsed)

  /** A program of one text language at the neutral layer ([[TextReading.toNeutral]]), without the shared patterns: the
    * parts reading keeps unsupported ([[UnsupportedPart.of]]).
    */
  val textToNeutral: SyncPipeline[RawProgram, NeutralProgram] = byTextReading(_.toNeutral)

  /** A program of one text language as its layout-free Normalized program ([[TextReading.comparable]]). */
  val rawComparable: SyncPipeline[RawProgram, LayoutFreeProgram] = byTextReading(_.comparable)

  /** Every definition of each module of a program of one text language with its path, and the module's kind
    * ([[TextReading.definitionPaths]]).
    */
  val definitionPaths: SyncPipeline[RawProgram, ModuleDefinitions] = byTextReading(_.definitionPaths)


}
