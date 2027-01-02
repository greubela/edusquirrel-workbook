package it.evadid.vm.conversion.scalacode

import it.evadid.vm.conversion.cfamily.NumericWidth
import it.evadid.vm.conversion.cfamily.NumericWidth.{Floating, Int32, Int32Overflowing, Int64, Unknown}
import it.evadid.vm.conversion.scalacode.ScalaTypeLowering.Collection

/** The types of Scala expressions as far as the source shows them in `facts`' program: Scala leaves most types out, and
  * what `/`, `+=` or `xs(0)` mean depends on them. `locals` are the variables visible at the expression with their
  * types, `owner` the class whose code it is.
  */
private[scalacode] final class ScalaExpressionTypes(facts: ScalaProgramFacts) {
  private val whole = ScalaType("Int")
  private val decimal = ScalaType("Double")
  private val truth = ScalaType("Boolean")
  private val text = ScalaType("String")

  def of(value: ScalaExpression[?], locals: Map[String, ScalaType], owner: Option[String]): Option[ScalaType] = {
    def typeOf(part: ScalaExpression[?]) = of(part, locals, owner)

    def called(receiver: Option[ScalaExpression[?]], name: String, types: Vector[ScalaType], arguments: Vector[ScalaExpression[?]]): Option[ScalaType] = receiver match {
      case None if locals.contains(name) => item(locals.get(name))
      case None => owner.flatMap(facts.method(_, name, arguments.size)).map(_._2.scalaType)
        .orElse(owner.flatMap(facts.attribute(_, name)).map(found => item(found._2.scalaType)))
        .orElse(facts.functions.get(name -> arguments.size))
        .orElse(facts.variables.get(name).map(item))
        .getOrElse(created(ScalaType(name), types, arguments, typeOf))
      case Some(ScalaName(_, collection)) if !locals.contains(collection) && ScalaTypeLowering.collection(collection).nonEmpty => name match {
        case "empty" => created(ScalaType(collection), types, Vector.empty, typeOf)
        case "from" => arguments.headOption.flatMap(typeOf).flatMap(ScalaTypeLowering.collectionOf).collect {
          case (_, items) => ScalaType.Applied(ScalaType.Named(Vector(collection)), items)
        }
        case _ => None
      }
      case Some(ScalaName(_, library)) if !locals.contains(library) && Set("math", "Math")(library) => mathematical(name, arguments.map(typeOf))
      case Some(ScalaName(_, holder)) if !locals.contains(holder) && facts.classes.contains(holder) => member(Some(ScalaType(holder)), name, arguments.size)
      case Some(computed) => member(typeOf(computed), name, arguments.size)
    }

    value match {
      case ScalaLiteral(_, kind, raw) => kind match {
        case ScalaLiteralKind.Integer => Some(whole)
        case ScalaLiteralKind.Decimal => Some(decimal)
        case ScalaLiteralKind.Text | ScalaLiteralKind.Character => Some(text)
        case ScalaLiteralKind.Boolean => Some(truth)
        case ScalaLiteralKind.OtherNumber => ScalaNumberLiteral.read(raw).toOption.map((read, _) =>
          if read == ScalaLiteralKind.Decimal then decimal else if raw.toUpperCase.endsWith("L") then ScalaType("Long") else whole)
        case ScalaLiteralKind.Null => None
      }
      case ScalaThis(_) => owner.map(ScalaType(_))
      case ScalaName(_, name) => locals.get(name).orElse(owner.flatMap(facts.attribute(_, name)).flatMap(_._2.scalaType))
        .orElse(facts.variables.get(name).flatten).orElse(called(None, name, Vector.empty, Vector.empty).filter(_ => facts.isFunction(name)))
      case ScalaParenthesized(_, inner) => typeOf(inner)
      case ScalaMember(_, receiver, name) => called(Some(receiver), name, Vector.empty, Vector.empty)
      case ScalaCall(_, receiver, name, types, arguments, _) => called(receiver, name, types, arguments)
      case ScalaApply(_, receiver@ScalaCall(_, Some(ScalaName(_, _)), "fill", _, _, _), Vector(filled)) =>
        typeOf(filled).map(element => (0 until receiver.arguments.size).foldLeft(element)((inner, _) => ScalaType.Applied(ScalaType.Named(Vector("ArrayBuffer")), Vector(inner))))
      case ScalaApply(_, receiver, _) => item(typeOf(receiver))
      case ScalaNew(_, constructed, arguments) => constructed match {
        case ScalaType.Applied(constructor, types) => created(constructor, types, Vector.empty, typeOf)
        case named => created(named, Vector.empty, arguments, typeOf)
      }
      case ScalaUnary(_, "!", _) => Some(truth)
      case ScalaUnary(_, _, operand) => typeOf(operand)
      case ScalaBinary(_, left, operator, right) => operator match {
        case "==" | "!=" | "<" | "<=" | ">" | ">=" | "&&" | "||" => Some(truth)
        case "+" if Seq(left, right).exists(typeOf(_).contains(text)) => Some(text)
        case "*" if typeOf(left).contains(text) => Some(text)
        case "+" | "-" | "*" | "/" | "%" => arithmetic(Seq(typeOf(left), typeOf(right)))
        case "|" | "&" | "&~" if typeOf(left).flatMap(ScalaTypeLowering.collectionOf).nonEmpty => typeOf(left)
        case "&" | "|" | "^" | "<<" | ">>" => arithmetic(Seq(typeOf(left), typeOf(right)))
        case _ => None
      }
      case _ => None
    }
  }

  /** A new object or collection, or none for a function nothing is known of. */
  private def created(constructor: ScalaType, types: Vector[ScalaType], arguments: Vector[ScalaExpression[?]],
      typeOf: ScalaExpression[?] => Option[ScalaType]): Option[ScalaType] = constructor match {
    case named: ScalaType.Named if ScalaTypeLowering.collection(named.name).nonEmpty =>
      val items = if types.nonEmpty then types else arguments.headOption.flatMap {
        case ScalaBinary(_, key, "->", item) => Seq(key, item).flatMap(typeOf(_)) match {
          case Seq(key, item) => Some(Vector(key, item))
          case _ => None
        }
        case first => typeOf(first).map(Vector(_))
      }.getOrElse(Vector.empty)
      Some(if items.isEmpty then named else ScalaType.Applied(named, items))
    case named if types.isEmpty && (facts.classes.contains(named.spelling) || named.spelling.endsWith("Exception")) => Some(named)
    case _ => None
  }

  /** What applying a value of type `collection` gives: an item or a dictionary's value, a text's letter, whether a set has an item. */
  private def item(collection: Option[ScalaType]): Option[ScalaType] =
    if collection.contains(text) then Some(text) else collection.flatMap(ScalaTypeLowering.collectionOf).flatMap {
      case (Collection.Set, _) => Some(truth)
      case (_, items) => items.lastOption
    }

  private def member(receiver: Option[ScalaType], name: String, arity: Int): Option[ScalaType] = name match {
    case "toInt" | "length" | "size" | "indexOf" if !receiver.exists(known => facts.classes.contains(known.spelling)) => Some(whole)
    case "toDouble" => Some(decimal)
    case "toLong" => Some(ScalaType("Long"))
    case "toString" => Some(text)
    case _ => receiver.flatMap { known =>
      if known == text then name match {
        case "trim" | "strip" | "toUpperCase" | "toLowerCase" | "substring" | "charAt" | "apply" => Some(text)
        case "contains" | "isEmpty" | "nonEmpty" => Some(truth)
        case _ => None
      } else ScalaTypeLowering.collectionOf(known) match {
        case Some((kind, items)) => name match {
          case "contains" | "isEmpty" | "nonEmpty" | "subsetOf" => Some(truth)
          case "slice" | "union" | "intersect" | "diff" => Some(known)
          case "apply" | "remove" | "head" | "last" if kind == Collection.List => items.headOption
          case "apply" | "getOrElse" if kind == Collection.Map => items.lastOption
          case _ => None
        }
        case None => facts.attribute(known.spelling, name).filter(_ => arity == 0).orElse(facts.method(known.spelling, name, arity)).flatMap(_._2.scalaType)
          // An attribute applied to a position, `team.names(0)`.
          .orElse(Option.when(arity == 1)(item(facts.attribute(known.spelling, name).flatMap(_._2.scalaType))).flatten)
      }
    }
  }

  private def mathematical(name: String, arguments: Seq[Option[ScalaType]]): Option[ScalaType] = name match {
    case "sqrt" | "pow" | "floor" | "ceil" | "random" | "Pi" | "PI" => Some(decimal)
    case "abs" | "max" | "min" | "floorDiv" | "floorMod" => arithmetic(arguments)
    case "round" => Some(ScalaType("Long"))
    case _ => None
  }

  private def arithmetic(operands: Seq[Option[ScalaType]]): Option[ScalaType] = NumericWidth.promoted(operands.map(_.fold(Unknown)(width))) match {
    case Floating => Some(decimal)
    case Int64 => Some(ScalaType("Long"))
    case Int32 | Int32Overflowing => Some(whole)
    case Unknown => None
  }

  private def width(value: ScalaType): NumericWidth = value.spelling match {
    case "Byte" | "Short" | "Int" => Int32
    case "Long" => Int64
    case "Double" | "Float" => Floating
    case _ => Unknown
  }

  /** How wide the number `value` may be, which decides what `/` and `%` mean in the shared tree. */
  def width(value: ScalaExpression[?], locals: Map[String, ScalaType], owner: Option[String]): NumericWidth = value match {
    case ScalaLiteral(_, ScalaLiteralKind.Integer, raw) => if raw.toIntOption.nonEmpty then Int32 else Int64
    case ScalaParenthesized(_, inner) => width(inner, locals, owner)
    case ScalaUnary(_, "-", inner) if !inner.isInstanceOf[ScalaLiteral[?]] => width(inner, locals, owner) match {
      case Int32 => Int32Overflowing
      case other => other
    }
    case ScalaBinary(_, left, "/", right) if Seq(left, right).forall(width(_, locals, owner) == Int32) => Int32
    case ScalaBinary(_, left, "+" | "-" | "*" | "/" | "%", right) => NumericWidth.promoted(Seq(left, right).map(width(_, locals, owner)))
    case ScalaMember(_, _, "toInt") => Int32Overflowing
    case _ => of(value, locals, owner).fold(Unknown)(width)
  }
}
