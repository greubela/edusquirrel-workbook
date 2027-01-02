package it.evadid.vm.blocks.snap

import it.evadid.core.datastructures.language.AppLanguage.HumanLanguage
import it.evadid.vm.blocks.snap.SnapBlock.Shape
import it.evadid.vm.state.snap.SnapScalaModel.*
import it.evadid.vm.state.snap.{SnapBlockCatalog, SnapBlockMarks}

/** Reads a Snap project as the blocks Snap shows for it in `language`, as Snap's own loading does (`store.js`, `loadBlock`
  * and `loadInput`; `blocks.js`, `labelPart`). A block Snap does not know becomes a gray block with its name and inputs, and
  * so do blocks with parts that are not drawn here, which are the rings around scripts and expressions.
  */
private[snap] final class SnapBlockReader(document: Document, language: HumanLanguage) {

  import SnapBlockReader.*

  private val texts: Map[String, String] = SnapBlockData.translations.getOrElse(language.localeCode, Map.empty)

  def translated(text: String): String = texts.getOrElse(text, text)

  private val stage: Option[Stage] = document.project.flatMap(project =>
    project.scenes.lift(project.selectedScene.getOrElse(1) - 1).orElse(project.scenes.headOption).flatMap(_.stage).orElse(project.legacyStage))

  /** The sprite whose scripts Snap shows, or the stage. */
  private val shown: Option[SnapElement] = stage.map(stage => stage.sprites.lift(stage.selectedSprite.getOrElse(1) - 1).orElse(stage.sprites.headOption).getOrElse(stage))

  private val categories: Map[String, SnapCategory] = {
    val own = document.root.descendants.collect { case category: Category =>
      for (name <- category.name; color <- category.element.attribute("color").flatMap(it.evadid.core.datastructures.color.RGBColor.parse)) yield name -> shade(color)
    }.flatten
    val added = SnapBlockCatalog.ExtraCategories.map((category, color) => category.xml -> shade(color))
    (SnapBlockData.colors ++ added ++ own).map((name, color) => name -> SnapCategory(name, color))
  }

  private def category(name: String): SnapCategory = categories.getOrElse(name, categories("other"))

  /** The program's own blocks: those of all sprites and those of the shown one. */
  private val globalDefinitions: Vector[OwnBlock] =
    document.project.toVector.flatMap(project => project.scenes.lift(project.selectedScene.getOrElse(1) - 1).orElse(project.scenes.headOption).getOrElse(project).definitions).map(OwnBlock(_))
  private val localDefinitions: Vector[OwnBlock] = shown.toVector.flatMap(_.definitions).map(OwnBlock(_))

  def program: SnapProgram = {
    val parts = shown.toVector.flatMap(_.element.named("scripts")).flatMap(_.element.elements)
    val scripts = parts.collect { case part: Script => part }
    val (started, others) = scripts.filter(_.blocks.nonEmpty).partition(_.blocks.headOption.flatMap(_.selector).contains("receiveGo"))
    val loose = others.map(part => (part.y, part.x) -> script(part)) ++
      parts.collect { case part: Comment => (part.y, part.x) -> comment(part, part.text) }
    val definitions = (globalDefinitions.map(_ -> false) ++ localDefinitions.map(_ -> true)).filterNot((own, _) => own.definition.helper.contains(true))
    SnapProgram(started.map(script), definitions.map(definition), loose.sortBy(_._1).map(_._2))
  }

  private def script(part: Script): Vector[SnapBlock] = part.blocks.map(block(_, isReporter = false))

  private def comment(element: Comment, text: String): SnapComment =
    SnapComment(text, element.width.getOrElse(90), element.collapsed.contains(true))

  private def block(element: BlockLike, isReporter: Boolean): SnapBlock = {
    val block = element match {
      case block: Block => block.variable.map(variable).getOrElse(primitive(block, isReporter))
      case block: CustomBlock => own(block, isReporter)
    }
    val note = element.element.named("comment").collectFirst { case comment: Comment => comment }
    val number = note.flatMap(note => SnapBlockMarks.numberIn(note.text))
    block.copy(number = number, comment = note.flatMap { note =>
      if number.isEmpty then Some(comment(note, note.text))
      else Some(SnapBlockMarks.withoutMark(note.text)).filter(_.trim.nonEmpty).map(comment(note, _))
    })
  }

  private def variable(name: String): SnapBlock =
    SnapBlock(Shape.Reporter, category("variables"), words(name).map(SnapPart.Label(_)))

  private def primitive(block: Block, isReporter: Boolean): SnapBlock = {
    val asked = block.selector.getOrElse("")
    val migration = SnapBlockData.migrations.getOrElse(asked, Map.empty)
    val selector = migration.text("selector").getOrElse(asked)
    val known = SnapBlockData.blocks.get(selector).map((kind, category, spec) => (kind, category, localized(spec)))
      .orElse(Injected.get(selector).map(added => (added.blockType, added.category, added.translations.getOrElse(language.localeCode, localized(added.spec)))))
      .filterNot((_, _, spec) => words(spec).exists(word => fields(word).text("type").contains("ring")))
    known.fold(unknown(asked, block, isReporter)) { (kind, categoryName, spec) =>
      val preset = migration.getOrElse("inputs", Nil).map(Given.Preset(_))
      val inputs = block.inputs.map(Given.Saved(_))
      val held = if migration.contains("variadic") then Vector(Given.Several(inputs)) else preset.toVector.padTo(migration.number("offset"), Given.Missing) match {
        case before if migration.contains("offset") => before.take(migration.number("offset")) ++ inputs ++ before.drop(migration.number("offset") + inputs.size)
        case before => inputs ++ before.drop(inputs.size)
      }
      val isStop = Stops(selector) || (selector == "doStopThis" && held.headOption.flatMap(_.value).exists(value => value.isConstant && value.text.length < 12))
      SnapBlock(shape(kind), category(categoryName), label(words(spec), held), isRule = selector == "receiveCondition", isLast = isStop)
    }
  }

  /** A call of one of the program's own blocks. */
  private def own(call: CustomBlock, isReporter: Boolean): SnapBlock = {
    val spec = call.selector.getOrElse("")
    (if call.isLocal then localDefinitions else globalDefinitions).find(_.spec == spec).fold(unknown(spec, call, isReporter)) { own =>
      val declared = own.names.map(own.declarations.get)
      SnapBlock(shape(own.kind), category(own.category), label(words(own.localized(language.localeCode)), call.inputs.map(Given.Saved(_)), declared, own.names),
        isLocal = call.isLocal, isRule = own.definition.isRuleHat)
    }
  }

  private def unknown(name: String, block: BlockLike, isReporter: Boolean): SnapBlock = {
    val labels = words(name).filterNot(isSlot).map(SnapPart.Label(_))
    SnapBlock(if isReporter then Shape.Reporter else Shape.Command, category("other"),
      labels ++ block.inputs.map(input => part("%s", Given.Saved(input))))
  }

  /** A definition as Snap's block editor shows it: a hat with the block's label, whose slots show their names and types, and
    * the block's script below.
    */
  private def definition(own: OwnBlock, isLocal: Boolean): Vector[SnapBlock] = {
    val parts = own.parsed.map { word =>
      if isSlot(word) then {
        val name = word.replace("%", "")
        SnapPart.Name(SnapBlock(Shape.Reporter, category("variables"), words(name + own.kindMark(name)).map(text =>
          if KindSymbols(text) then symbol(text) else SnapPart.Label(text))))
      }
      else part(word, Given.Missing)
    }
    val label = SnapBlock(shape(own.kind), category(own.category), SnapPart.Gap +: parts.flatMap(Vector(_, SnapPart.Gap)), isLocal = isLocal, isRule = own.definition.isRuleHat)
    val variables = own.definition.element.named("variables").flatMap(_.element.named("list")).collect { case list: ListValue => list.items.flatMap(_.value) }.flatten
    val declared = if variables.isEmpty then Vector.empty else Vector(SnapPart.LineBreak, part("%blockVars", Given.Several(variables.map(Given.Saved(_)))))
    SnapBlock(Shape.Hat, category("control"), SnapPart.Nested(label) +: declared) +: own.definition.body.flatMap(script)
  }

  /** The parts of a label of `words`, its slots holding what is `held`. */
  private def label(words: Vector[String], held: Vector[Given], declared: Vector[Option[InputDefinition]] = Vector.empty, names: Vector[String] = Vector.empty): Vector[SnapPart] =
    words.zip(words.scanLeft(0)((slots, word) => if isSlot(word) then slots + 1 else slots)).map { (word, slot) =>
      if !isSlot(word) then part(word, Given.Missing)
      else part(word, held.lift(slot).getOrElse(Given.Missing), declared.lift(slot).flatten, names.lift(slot))
    }

  /** What a word of a label stands for. */
  private def part(word: String, held: Given, declared: Option[InputDefinition] = None, name: Option[String] = None): SnapPart = {
    val info = fields(word)
    val value = held.value.orElse(info.text("value").map(Value.of))
    held.reporter match {
      case Some(reporter) if word.startsWith("%mult") || word.startsWith("%group") || info.text("type").contains("multi") =>
        val collapsed = declared.fold(info.text("collapse"))(_.collapse).filter(_.nonEmpty).getOrElse("input list:")
        SnapPart.Labelled(SnapPart.Label(translated(collapsed)), block(reporter, isReporter = true))
      case Some(reporter) => SnapPart.Nested(block(reporter, isReporter = true))
      case None if word.startsWith("%mult") && word.length > 5 => variadic(Vector(word.drop(5)), Map.empty, held, declared)
      case None if word.startsWith("%group") && word.length > 6 => variadic(word.drop(7).split('%').toVector.map("%" + _), Map.empty, held, declared)
      case None if word == "$nl" => SnapPart.LineBreak
      case None => info.text("type").getOrElse("") match {
        case "input" =>
          val isReadOnly = info.isTagged("read-only") || declared.flatMap(_.readonly).contains(true)
          val hasMenu = info.contains("menu") || declared.exists(_.element.named("options").exists(_.text.nonEmpty))
          val isFlag = value.exists(shown => shown.isConstant && shown.text == "__shout__go__")
          SnapPart.Input(value.filterNot(_ => isFlag).fold("")(shown => if shown.isConstant then translated(shown.text) else shown.text),
            isNumeric = Seq("numeric", "alphanum", "numstring").exists(info.isTagged), isReadOnly, hasMenu, isConstant = value.exists(_.isConstant),
            symbol = Seq(symbol("$greenflag")).collectFirst { case flag: SnapPart.Icon if isFlag => flag })
        case "text entry" => SnapPart.Lines(value.fold("")(_.text), isCode = info.isTagged("monospace"))
        case "boolean" => SnapPart.Truth(value.flatMap(_.text.toBooleanOption), isStatic = info.isTagged("static") || declared.flatMap(_.irreplaceable).contains(true))
        case "color" => SnapPart.ColorInput(held.color.getOrElse(DefaultColor))
        case "slot" => SnapPart.Data(info.text("kind") match {
          case Some("list") => SnapPart.DataKind.List
          case Some("process") => SnapPart.DataKind.Process
          case _ => SnapPart.DataKind.Object
        })
        case "c" | "command slot" => SnapPart.Slot(held.script.toVector.flatMap(script), isLoop = info.isTagged("loop"))
        case "template" => SnapPart.Name(variable(value.map(_.text).filter(_.nonEmpty).orElse(name).getOrElse(info.text("label").getOrElse(""))))
        case "variable" => SnapPart.Name(variable(translated("Input name")))
        case "multi" => variadic(info.getOrElse("slots", Nil).toVector, info, held, declared = None)
        case "break" => SnapPart.LineBreak
        case "symbol" => symbol(word)
        case _ if isSymbol(word) => symbol(word)
        case _ => SnapPart.Label(word)
      }
    }
  }

  /** A symbol of Snap's label parts, or one named as `$name-size-red-green-blue`. One not drawn here shows its name. */
  private def symbol(word: String): SnapPart = {
    val info = fields(word)
    val tokens = word.drop(1).split('-').toVector
    val held = tokens.slice(2, 5).flatMap(_.toDoubleOption)
    val channels = info.getOrElse("color", Nil).flatMap(_.toDoubleOption).toVector ++ held.padTo(3, 255.0)
    val isOwn = info.isTagged("protected") || tokens.size > 2
    val scale = if info.isEmpty then tokens.lift(1).flatMap(_.toDoubleOption).getOrElse(1.2) else info.text("scale").flatMap(_.toDoubleOption).getOrElse(1.0)
    SnapSymbol.named(info.text("name").getOrElse(tokens(0))).fold(SnapPart.Label(tokens(0)))(known =>
      SnapPart.Icon(known, FontSize * scale, Option.when(isOwn)(SnapShade(channels(0), channels(1), channels(2)))))
  }

  /** A growing slot of inputs of the kinds `slots` in turn. */
  private def variadic(slots: Vector[String], info: Map[String, Seq[String]], held: Given, declared: Option[InputDefinition]): SnapPart.Variadic = {
    def lines(text: Option[String]) = text.toVector.flatMap(_.split('\n')).map(_.trim).filter(_.nonEmpty)
      .map(line => if line.startsWith(Constant) then translated(line.drop(Constant.length)) else line)

    // A group is written as a label with its slots.
    val group = info.text("group").map(label => words(localized(label)))
    val kinds = group.fold(slots)(_.filter(isSlot))
    val labels: Vector[String] = group.map { words =>
      words.foldLeft(Vector(Vector.empty[String])) { (done, word) => if isSlot(word) then done :+ Vector.empty else done.init :+ (done.last :+ word) }.map(_.mkString(" "))
    }.getOrElse(declared.fold(info.getOrElse("label", Nil).toVector.map(translated))(declared => lines(declared.expand)))
    val infix = declared.fold(info.text("infix").map(translated))(_.separator).filter(_.nonEmpty)
    val collapsed = declared.fold(info.text("collapse").map(translated))(_.collapse).filter(_.nonEmpty)
    val minimum = declared.fold(if infix.isEmpty then info.number("min") else 0)(_.minimum.fold(0)(_.toInt))
    val initial = declared.fold(math.max(info.number("min"), info.number("defaults")))(_.initial.getOrElse(0))
    val inputs = held.several.getOrElse(Vector.fill(initial)(Given.Missing)).padTo(minimum, Given.Missing)
    val contents = inputs.zipWithIndex.flatMap { (input, index) =>
      val between = Option.when(index > 0)(infix.orElse(Option.when(labels.size > 1)(labels(index % (if kinds.size > 1 then kinds.size else labels.size))))).flatten.filter(_.nonEmpty)
      val after = Option.when(kinds.size > 1 && labels.size == kinds.size + 1 && (index + 1) % kinds.size == 0)(labels.last).filter(_.nonEmpty)
      between.map(part(_, Given.Missing)) ++: part(kinds(index % kinds.size), input) +: after.map(part(_, Given.Missing)).toVector
    }
    SnapPart.Variadic(contents, inputs.size, labels.headOption.filter(_.nonEmpty).map(part(_, Given.Missing)), collapsed.map(part(_, Given.Missing)),
      minimum, declared.fold(info.number("max"))(_.maximum.fold(0)(_.toInt)), isStatic = kinds == Vector("%t") || info.isTagged("static") || declared.flatMap(_.irreplaceable).contains(true),
      holdsSlots = kinds.contains("%cs"))
  }

  /** A label in the shown language, its slots where the translation puts them (`localizeBlockSpec`). */
  private def localized(label: String): String = {
    def isFilled(word: String) = isSlot(word) || isSymbol(word) || word == "%br"

    val filled = words(label).filter(isFilled)
    val translation = words(translated(words(label).map(word => if isFilled(word) then "_" else word).mkString(" "))).map(word => if isFilled(word) then "_" else word)
    translation.zip(translation.scanLeft(0)((count, word) => if word == "_" then count + 1 else count))
      .map((word, index) => if word == "_" then filled.lift(index).getOrElse("") else word).mkString(" ")
  }
}

private[snap] object SnapBlockReader {
  /** The size of Snap's labels, which its symbols are sized by. */
  private val FontSize = 10.0
  private val Constant = "$_"
  private val DefaultColor = SnapShade(145, 26, 68)
  /** Commands that nothing can follow (`isStop` in `blocks.js`); `stop` depends on what it stops. */
  private val Stops = Set("doForever", "doReport", "removeClone", "doSwitchToScene")
  /** The symbols that name the type of a slot in a definition. */
  private val KindSymbols = Set("$turtleOutline", "$gearBig", "$pipette")
  private val Injected: Map[String, SnapBlockCatalog.ExtraBlockSpec] = SnapBlockCatalog.InjectedBlocks.toMap

  private def shade(color: it.evadid.core.datastructures.color.RGBColor): SnapShade = SnapShade(color.red, color.green, color.blue)

  private def words(label: String): Vector[String] = label.split(" ", -1).toVector

  private def isSlot(word: String): Boolean = word.length > 1 && word.startsWith("%") && word != "%br"

  private def isSymbol(word: String): Boolean = word.length > 1 && word.startsWith("$")

  private def fields(word: String): Map[String, Seq[String]] = SnapBlockData.labelParts.getOrElse(word, Map.empty)

  extension (fields: Map[String, Seq[String]]) {
    private def text(name: String): Option[String] = fields.get(name).flatMap(_.headOption)
    private def number(name: String): Int = text(name).flatMap(_.toIntOption).getOrElse(0)
    private def isTagged(tag: String): Boolean = text("tags").exists(_.split(' ').contains(tag))
  }

  private def shape(kind: String): Shape = kind match {
    case "hat" => Shape.Hat
    case "reporter" => Shape.Reporter
    case "predicate" => Shape.Predicate
    case _ => Shape.Command
  }

  /** The text in a slot. A `constant` stands for a choice of its menu. */
  private final case class Value(text: String, isConstant: Boolean)

  private object Value {
    def of(text: String): Value = if text.startsWith(Constant) then Value(text.drop(Constant.length), isConstant = true) else Value(text, isConstant = false)
  }

  /** What a slot holds: what the project saved, what the replacement of an older block presets, or several inputs of a growing slot. */
  private enum Given {
    case Saved(element: SnapElement)
    case Preset(text: String)
    case Several(inputs: Vector[Given])
    case Missing

    def reporter: Option[BlockLike] = this match {
      case Saved(block: BlockLike) => Some(block)
      case _ => None
    }

    def script: Option[Script] = this match {
      case Saved(script: Script) => Some(script)
      case _ => None
    }

    def color: Option[SnapShade] = this match {
      case Saved(color: Color) => color.value.map(shade)
      case _ => None
    }

    def value: Option[Value] = this match {
      case Saved(literal: Literal) => Some(literal.option.fold(Value(literal.boolean.fold(literal.value)(_.text), isConstant = false))(option => Value(option.text, isConstant = true)))
      case Saved(truth: BooleanValue) => Some(Value(truth.text, isConstant = false))
      case Preset(text) => Some(Value.of(text))
      case _ => None
    }

    def several: Option[Vector[Given]] = this match {
      case Saved(list: ListValue) => Some(list.element.elements.map(Saved(_)))
      case Several(inputs) => Some(inputs)
      case _ => None
    }
  }

  /** One of the program's own blocks. */
  private final case class OwnBlock(definition: BlockDefinition) {
    val kind: String = definition.element.attribute("type").getOrElse("command")
    val category: String = definition.category.fold("other")(_.xml)

    /** The words of the label, where a slot is named as `%'name of the slot'`. */
    val parsed: Vector[String] = {
      val (done, last, _) = definition.spec.getOrElse("").foldLeft((Vector.empty[String], "", false)) { case ((done, word, isQuoted), letter) =>
        if letter == '\'' then (done, word, !isQuoted)
        else if letter == ' ' && !isQuoted then (done :+ word, "", isQuoted)
        else (done, word + letter, isQuoted)
      }
      done :+ last
    }
    val names: Vector[String] = parsed.filter(isSlot).map(_.drop(1))
    val declarations: Map[String, InputDefinition] = names.zip(definition.inputs).toMap

    private def typeOf(name: String): String = declarations.get(name).flatMap(_.inputType).getOrElse("%s")

    /** The label with the types of its slots, by which calls name the block. */
    val spec: String = parsed.map(word => if isSlot(word) then typeOf(word.drop(1)) else if word == "$nl" then "%br" else word).mkString(" ").trim

    /** The label in the language, unless its translation has other slots. */
    def localized(language: String): String = {
      val slots = words(spec).filter(isSlot)
      val translations = definition.element.named("translations").flatMap(_.text.split('\n')).map(_.split(":", 2)).collect { case Array(code, label) => code.trim -> label.trim }.toMap
      translations.get(language).map(words).filter(label => !label.exists(isSlot) && label.count(_ == "_") == slots.size)
        .fold(spec)(label => label.zip(label.scanLeft(0)((count, word) => if word == "_" then count + 1 else count))
          .map((word, index) => if word == "_" then slots(index) else word).mkString(" "))
    }

    /** What the block editor shows after a slot's name: a sign for its type and its usual value (`defTemplateSpecFragment`). */
    def kindMark(name: String): String = {
      val usual = declarations.get(name).map(declared => declared.element.children.collect { case text: Text => text.value; case text: CData => text.value }.mkString).filter(_.nonEmpty)
      val preset = usual.fold("")(" = " + _)
      typeOf(name) match {
        case "%upvar" => " \u2191" + preset
        case "%scriptVars" => " \u2191..."
        case kind if kind.contains("%mult") || kind.contains("%group") || Set("%receive", "%send", "%elseif")(kind) => "..."
        case "%cs" | "%ca" | "%loop" | "%cmdRing" | "%repRing" | "%predRing" | "%anyUE" | "%boolUE" | "%nUE" => " \u03bb"
        case "%b" => " ?"
        case "%l" => " \ufe19"
        case "%obj" => " $turtleOutline"
        case "%p" => " $gearBig"
        case "%clr" => " $pipette"
        case "%adt" => " {}" + preset
        case "%n" => " #" + preset
        case "%mlt" | "%code" => " \u00b6" + preset
        case "%emoji" => if usual.isEmpty then " :)" else " :) = "
        case _ => preset
      }
    }
  }
}
