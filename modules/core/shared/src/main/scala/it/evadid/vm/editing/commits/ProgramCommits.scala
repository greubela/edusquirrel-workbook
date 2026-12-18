package it.evadid.vm.editing.commits

import it.evadid.core.datastructures.language.AppLanguage.ProgrammingLanguage
import it.evadid.vm.conversion.{ConversionChange, ProgrammingStateConverter}
import it.evadid.vm.conversion.layer.{StructureDefinition, StructurePath, StructureType}
import it.evadid.vm.editing.text.{ProgramOwners, PythonMethodEditing}
import it.evadid.vm.editing.text.ProgramOwners.Owners
import it.evadid.vm.naming.BeEntityName
import it.evadid.vm.conversion.layer.{SourceSpan, SourceText}
import it.evadid.vm.state.ProgrammingStateTextBased.SingleModule

/** A structure editor's drafts of a Java or Python program and their commits: pure functions over the committed
  * program and its [[ProgramCommits.Drafts]], the new text of definitions keyed by their path in the committed program
  * ([[StructurePath]]).
  *
  * A draft is the text of a whole method (`[class Main, function draw(int)]`), of a whole owner (a class with the text
  * before it, `[class Main]`, or Python's module code, [[StructurePath.moduleCode]]) or of the whole program
  * ([[StructurePath.program]], when owners are added, removed or reordered, or a text typed whole where its owners
  * would be written elsewhere, [[typed]]). Drafts are disjoint: no draft's path lies within another's. Owner and method
  * drafts keep the text as the editor wrote it ([[shown]]), so committing never changes what an editor shows, and a
  * commit puts each owner back where it was read from ([[ProgramOwners.written]]), so the rest of the program stays as
  * written; a program draft is committed as its text. An owner's methods and their spans are its
  * text's definitions ([[it.evadid.vm.conversion.SourceView.definitions]]). Each draft has a [[CommitSize]]; automatic
  * commits ([[automatic]]) take the `Easy` ones, and of the others the parts that commit alone ([[DraftParts]]); forced
  * ones ([[forced]]) everything up to `Unreadable`, whole. A commit stores the text as typed: what reading it changes
  * ([[rewrites]]) matters only where the program is converted or run, which warn of it.
  */
object ProgramCommits {
  type Sources = Seq[(BeEntityName, String)]
  type Drafts = Map[StructurePath, String]

  /** A commit's outcome: the committed program, the drafts left (keyed in it) and, of a forced commit, the committed
    * drafts whose reading rewrites code ([[rewrites]]), with what reading changes in each, which converting the editor's
    * state reports.
    */
  final case class Commit(program: SingleModule, drafts: Drafts,
      rewritten: Map[StructurePath, Vector[ConversionChange]])

  /** The path drafts of the owner stored as `owner` are keyed by: its class, or the module code. */
  def ownerPath(owner: BeEntityName): StructurePath =
    if owner == PythonMethodEditing.module then StructurePath.moduleCode
    else StructurePath(Vector(StructureDefinition(StructureType.Class, owner.spelling())))

  /** The owners `program` shows with `drafts`, as the editor wrote them: each owner's draft (stored under the class it
    * declares, [[ProgramOwners.keyAfter]]) or its committed text with its methods' drafts; a program draft's owners are
    * read from its text.
    */
  def shown(program: SingleModule, drafts: Drafts): Owners = {
    val language = program.associatedLanguage
    drafts.get(StructurePath.program).fold {
      val committed = program.owners
      committed.indices.foldLeft(Vector.empty[(BeEntityName, String)]) { (done, index) =>
        val (owner, text) = committed(index)
        val path = ownerPath(owner)
        done :+ drafts.get(path).fold(owner -> withMethods(language, path, text, methodDrafts(path, drafts))) { draft =>
          ProgramOwners.keyAfter(language, owner, draft, done.map(_._1) ++ committed.drop(index + 1).map(_._1)) -> draft
        }
      }
    }(text => program.withModuleText(text).owners)
  }

  /** The drafts with which `program` shows `owners` ([[shown]]): per owner the methods whose text changed, or the owner,
    * where the owners keep their number; else the whole program. Owners that only split the program's text differently
    * are no drafts.
    */
  def drafts(program: SingleModule, owners: Owners): Drafts = {
    val language = program.associatedLanguage
    val committed = program.owners
    if owners == committed then Map.empty
    else Option.when(committed.size == owners.size)(committed.zip(owners).flatMap { case ((owner, before), (key, after)) =>
      if owner == key && before == after then Map.empty
      else {
        val path = ownerPath(owner)
        Option.when(owner == key)(changedMethods(language, path, before, after)).flatten
          .fold(Map(path -> after))(_.map((definition, text) => (path / definition) -> text))
      }
    }.toMap).filter(found => shown(program, found) == owners).getOrElse {
      val text = program.withOwners(owners).text
      if text == program.text then Map.empty else Map(StructurePath.program -> text)
    }
  }

  /** The drafts with which `program` shows the program text `text` typed as a whole, read like raw
    * text (`SingleModule.withText`: trimmed, Python's open blocks with `pass`): those of its
    * owners ([[drafts]]) where [[written]] writes them as read, up to the whitespace around owners while no owner is
    * added or removed (owners joined anew are separated by a blank line); else a program draft of the text read, e.g. for
    * Python's module code typed right before a class, which its owner alone would write after it.
    */
  def typed(program: SingleModule, text: String): Drafts = {
    val read = program.withText(text)
    val found = drafts(program, read.owners)

    def code(value: String) = if read.owners.map(_._1) == program.owners.map(_._1) then value.filterNot(_.isWhitespace) else value

    if code(written(program, found, shown(program, found)).text) == code(read.text) then found else Map(StructurePath.program -> read.text)
  }

  /** The program text `program` shows with `drafts` (as its owners `owners`, [[shown]]) and where each owner is written
    * in it: a program draft's text, else the owners written where `program` holds them ([[ProgramOwners.written]]).
    */
  def written(program: SingleModule, drafts: Drafts, owners: Owners): ProgramOwners.Written =
    drafts.get(StructurePath.program).fold(ProgramOwners.written(program.parsed, program.text, owners, program.holdsModuleCode))(text =>
      ProgramOwners.written(program.withModuleText(text).parsed, text, owners, program.holdsModuleCode))

  /** `program` as it shows `drafts`: with the text they write ([[written]]). */
  def showing(program: SingleModule, drafts: Drafts): SingleModule =
    if drafts.isEmpty then program else program.withModuleText(written(program, drafts, shown(program, drafts)).text)

  /** Whether committing `drafts` changes `program`'s text: drafts that differ from it only in the whitespace around an
    * owner are none.
    */
  def pending(program: SingleModule, drafts: Drafts): Boolean =
    drafts.nonEmpty && showing(program, drafts).text != program.text

  /** The size of each draft: a method's by [[methodSize]], an owner's by whether it reads completely, the program's by
    * whether all its owners do. A draft of nothing `program` defines is `Impossible`.
    */
  def sizes(program: SingleModule, drafts: Drafts): Map[StructurePath, CommitSize] = {
    val language = program.associatedLanguage
    drafts.map { (path, draft) =>
      path -> (if clashes(program, path, draft) then CommitSize.Impossible
      else if path.isProgram then
        if program.withModuleText(draft).owners.exists((_, text) => !readable(language, text)) then CommitSize.Unreadable else CommitSize.Easy
      else program.owners.find((owner, _) => path.startsWith(ownerPath(owner))) match {
        case Some((owner, _)) if path == ownerPath(owner) => if readable(language, draft) then CommitSize.Easy else CommitSize.Unreadable
        case Some((owner, before)) => outline(language, ownerPath(owner), before).flatMap(old => old.methods.find(_._1 == path.definitions.last)
          .map((_, span) => methodSize(language, ownerPath(owner), before, old, span, draft))).getOrElse(CommitSize.Impossible)
        case None => CommitSize.Impossible
      })
    }
  }

  /** The names of the classes `program` defines more than once ([[ProgramOwners.sameName]]), as first written. */
  def repeatedClasses(program: SingleModule): Set[String] =
    program.parsed.classes.map(_._1).groupBy(name => BeEntityName.fromCodeString(name).universalInterpretation())
      .collect { case (_, names) if names.size > 1 => names.head }.toSet

  /** Whether the owner or program draft `draft` at `path` defines a class of a name another class of `program` has (a
    * class renamed or added under a taken name): it never commits, as the two classes would become one owner
    * ([[ProgramOwners]]); the editor marks it ([[UncommittedChanges.clashing]]). Classes `program` already defines
    * twice do not hold back a draft.
    */
  private def clashes(program: SingleModule, path: StructurePath, draft: String): Boolean =
    path.definitions.forall(_.typeToDefine != StructureType.Function) &&
      (repeatedClasses(showing(program, Map(path -> draft))) -- repeatedClasses(program)).nonEmpty

  /** The paths of the drafts of size up to `size`. */
  def upTo(program: SingleModule, drafts: Drafts, size: CommitSize): Set[StructurePath] =
    sizes(program, drafts).collect { case (path, found) if found.ordinal <= size.ordinal => path }.toSet

  /** `program` with the drafts at `paths` committed, and the drafts left, keyed in the committed program, with which it
    * shows what `program` showed with `drafts`. Libraries the committed text calls are added.
    */
  def committed(program: SingleModule, drafts: Drafts, paths: Set[StructurePath])
  : (SingleModule, Drafts) = {
    val chosen = drafts.filter((path, _) => paths(path))
    if chosen.isEmpty then (program, drafts)
    else {
      val next = showing(program, chosen)
      (next, this.drafts(next, shown(program, drafts)))
    }
  }

  /** A forced commit (D3): every draft up to `Unreadable`, rewritten or not; `Impossible` ones stay. */
  def forced(program: SingleModule, drafts: Drafts): Commit = {
    val chosen = upTo(program, drafts, CommitSize.Unreadable)
    val (next, left) = committed(program, drafts, chosen)
    Commit(next, left, if next == program then Map.empty
    else chosen.toVector.map(path => path -> rewrites(program, next, path)).filter(_._2.nonEmpty).toMap)
  }

  /** An automatic commit (D3): the `Easy` drafts, as typed, whatever reading them changes. Of the drafts held back, the
    * parts that commit on their own do ([[DraftParts]]).
    */
  def automatic(program: SingleModule, drafts: Drafts): Commit = {
    val (whole, held) = committed(program, drafts, upTo(program, drafts, CommitSize.Easy))
    val (next, left) = DraftParts.committed(whole, held)
    Commit(next, left, Map.empty)
  }

  /** What reading `candidate` changes within the definition at `path` (the `reading` of
    * [[ProgrammingStateConverter.conversionAnalysis]], cached per text) that reading `program` does not: only new changes count. Changes outside every definition belong
    * to owner and program drafts (Java's text before a class is its owner's).
    */
  def rewrites(program: SingleModule, candidate: SingleModule,
      path: StructurePath): Vector[ConversionChange] = {
    val ofMethod = path.definitions.exists(_.typeToDefine == StructureType.Function)

    def within(state: SingleModule) = ProgrammingStateConverter.conversionAnalysis(state.state, Nil).reading
      .filter(_.path.forall(at => at.startsWith(path) || (at.isProgram && !ofMethod)))

    val known = within(program).map(_.copy(location = None)).groupBy(identity).view.mapValues(_.size).toMap
    within(candidate).groupBy(_.copy(location = None)).toVector.flatMap((change, found) => found.drop(known.getOrElse(change, 0)))
  }

  /** The drafts of `before` that remain valid in `after` after an outside change of the answer (another tab, a reload,
    * a reset): those whose definition reads the same in both; the others are dropped.
    */
  def rebased(before: SingleModule, after: SingleModule, drafts: Drafts): Drafts =
    if before == after || drafts.isEmpty then drafts
    else {
      val kept = drafts.filter((path, _) => !path.isProgram && definitionText(before, path).exists(text => definitionText(after, path).contains(text)))
      this.drafts(after, shown(after, kept))
    }

  /** The methods of `program`'s owners, the definitions method drafts replace, with their committed text, in program
    * order; a method whose path another method of its owner has (a redefinition) is none.
    */
  def methods(program: SingleModule): Vector[(StructurePath, String)] =
    program.owners.flatMap { (owner, text) =>
      val at = ownerPath(owner)
      outline(program.associatedLanguage, at, text).toVector.flatMap { found =>
        val definitions = found.methods.map(_._1)
        found.methods.collect { case (definition, span) if definitions.count(_ == definition) == 1 => (at / definition) -> span.text(text) }
      }
    }

  /** The committed text of the owner or method at `path`. */
  private def definitionText(program: SingleModule, path: StructurePath): Option[String] =
    program.owners.find((owner, _) => path.startsWith(ownerPath(owner))).flatMap { (owner, text) =>
      if path == ownerPath(owner) then Some(text)
      else outline(program.associatedLanguage, ownerPath(owner), text).flatMap(_.methods.find(_._1 == path.definitions.last)).map(_._2.text(text))
    }

  /** The drafts of the methods of the owner at `owner`, by their definitions. */
  private def methodDrafts(owner: StructurePath, drafts: Drafts): Map[StructureDefinition, String] = drafts.collect {
    case (path, draft) if path.definitions.size == owner.definitions.size + 1 && path.startsWith(owner) => path.definitions.last -> draft
  }

  /** The `text` of the owner at `owner` with the methods of `drafts` replaced, from the last one, so earlier offsets stay. */
  private[commits] def withMethods(language: ProgrammingLanguage, owner: StructurePath, text: String, drafts: Map[StructureDefinition, String]): String =
    if drafts.isEmpty then text
    else outline(language, owner, text).fold(text)(found => SourceText.replaced(text, found.methods.collect {
      case (definition, span) if drafts.contains(definition) => (span.start, span.end, drafts(definition))
    }))

  /** The methods whose text changed from `before` to `after`, both texts of the owner at `owner`: each changed method
    * where the owner keeps its text besides its methods and their definitions, else the one method holding every change
    * if that change makes the rest of the owner read differently (it is `Impossible`, [[methodSize]]); `None` when the
    * change is the owner's: members added or removed, also right before a method, or a method renamed.
    */
  private def changedMethods(language: ProgrammingLanguage, owner: StructurePath, before: String, after: String): Option[Map[StructureDefinition, String]] =
    outline(language, owner, before).filter(old => old.methods.map(_._1).distinct.size == old.methods.size).flatMap { old =>
      outline(language, owner, after).filter(now => now.skeleton == old.skeleton && now.methods.map(_._1) == old.methods.map(_._1))
        .map(now => old.methods.zip(now.methods).collect {
          case ((definition, span), (_, edited)) if span.text(before) != edited.text(after) => definition -> edited.text(after)
        }.toMap)
        .orElse(changedWithin(before, after, old).filterNot((_, span) => keepsRest(language, before, after, span))
          .map(method => Map(method._1 -> after.substring(method._2.start, method._2.end + after.length - before.length))))
    }

  /** Whether `after`, which is `before` with its method at `span` replaced, reads the rest of `before` as it does: every
    * definition outside the replaced text stays where it was, every one around it keeps its extent. Text typed at a
    * method's start, which the common prefix of both texts places within it, may be a new member read before it.
    */
  private def keepsRest(language: ProgrammingLanguage, before: String, after: String, span: SourceSpan): Boolean = {
    /** The definitions of `text` outside its replaced `[span.start, end)`, at their offsets in `before`. */
    def rest(text: String, end: Int): Set[(StructurePath, Option[Int], Option[Int])] = {
      def back(offset: Int) = Option.when(offset <= span.start || end <= offset)(if end <= offset then offset - end + span.end else offset)

      ProgrammingStateConverter.source(text, language).definitions.collect {
        case StructurePath.Defined(path, at) if !(span.start <= at.start && at.end <= end) => (path, back(at.start), back(at.end))
      }.toSet
    }

    rest(after, span.end + after.length - before.length) == rest(before, span.end)
  }

  /** An owner's text with its methods cut out (`skeleton`), and its methods' definitions and spans in order. */
  private[commits] final case class Outline(skeleton: String, methods: Vector[(StructureDefinition, SourceSpan)])

  /** The method of `old` (the outline of `before`) that holds all of the text changed in `after`, if one does; text
    * added right after a method (at the end of a Python class) is the owner's.
    */
  private def changedWithin(before: String, after: String, old: Outline): Option[(StructureDefinition, SourceSpan)] = {
    val prefix = before.iterator.zip(after.iterator).takeWhile(_ == _).size
    val suffix = before.reverseIterator.zip(after.reverseIterator).takeWhile(_ == _).size.min(before.length - prefix).min(after.length - prefix)
    old.methods.find((_, span) => span.start <= prefix && prefix < span.end && before.length - suffix <= span.end)
  }

  /** `Easy` when the text `before` of the owner at `owner` (outlined as `old`) with its method at `span` replaced by
    * `edited` keeps its other text and methods and the method reads completely, `Unreadable` when the method holds text
    * the grammar cannot read, `Impossible` when it changes how the rest of the owner reads (e.g. an unclosed brace
    * swallowing the next method).
    */
  private def methodSize(language: ProgrammingLanguage, owner: StructurePath, before: String, old: Outline, span: SourceSpan,
      edited: String): CommitSize = {
    val candidate = SourceText.replaced(before, span.start, span.end, edited)
    outline(language, owner, candidate) match {
      case Some(read) if read.skeleton == old.skeleton && read.methods.map(_._1) == old.methods.map(_._1) =>
        if readable(language, edited, within = read.methods.find(_._2.start == span.start).map(_._2), whole = candidate)
        then CommitSize.Easy else CommitSize.Unreadable
      case _ => CommitSize.Impossible
    }
  }

  /** Whether `text`, or the part of `whole` at `within`, holds nothing the grammar cannot read. */
  private def readable(language: ProgrammingLanguage, text: String, within: Option[SourceSpan] = None, whole: String = ""): Boolean =
    within.fold(ProgrammingStateConverter.source(text, language).unreadable.isEmpty)(span =>
      !ProgrammingStateConverter.source(whole, language).unreadable.exists(span.contains))

  /** The methods of the owner at `owner` in its `text`, the functions its text defines directly within it, by their
    * definition paths and spans ([[it.evadid.vm.conversion.SourceView.definitions]]); `None` when the text does not
    * define the owner (module code it always does).
    */
  private[commits] def outline(language: ProgrammingLanguage, owner: StructurePath, text: String): Option[Outline] = {
    val view = ProgrammingStateConverter.source(text, language)
    val definitions = if owner == StructurePath.moduleCode then view.moduleCodeDefinitions else view.definitions
    Option.when(owner == StructurePath.moduleCode || definitions.exists(_.path == owner)) {
      val found = definitions.collect {
        case StructurePath.Defined(path, span) if path.definitions.size == owner.definitions.size + 1 && path.startsWith(owner) &&
          path.definitions.last.typeToDefine == StructureType.Function => path.definitions.last -> span
      }.sortBy(_._2.start)
      val skeleton = found.foldRight(text)((method, rest) => rest.substring(0, method._2.start) + "\u0000" + rest.substring(method._2.end))
      Outline(skeleton, found)
    }
  }
}
