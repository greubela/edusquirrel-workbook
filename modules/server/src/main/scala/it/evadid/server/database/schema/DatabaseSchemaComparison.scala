package it.evadid.server.database.schema

/** How a column of the database differs from the script's. */
enum ColumnAspect(val description: String) {
  case Length extends ColumnAspect("length differs")
  case Nullability extends ColumnAspect("nullability differs")
  case AutoIncrement extends ColumnAspect("auto-increment differs")
  case Collation extends ColumnAspect("collation differs")
  case TimestampPrecision extends ColumnAspect("timestamp precision differs")
  case EnumValues extends ColumnAspect("enum values differ")
}

/** One way a table of the database differs from the script's; [[describe]] says it for an operator. */
enum SchemaConflict {
  case MissingColumn(table: String, column: String)
  case UnexpectedColumn(table: String, column: String)
  case TypeDiffers(table: String, column: String, found: String, expected: String)
  case ColumnDiffers(table: String, column: String, aspect: ColumnAspect)
  case PrimaryKeyDiffers(table: String)
  case MissingUniqueKey(table: String, columns: Seq[String])
  case UnexpectedUniqueKey(table: String, columns: Seq[String])
  case ForeignKeyDiffers(table: String, columns: Seq[String])
  case UnexpectedForeignKey(table: String, columns: Seq[String])

  def describe: String = this match {
    case MissingColumn(table, column) => s"$table.$column is missing"
    case UnexpectedColumn(table, column) => s"$table.$column is unexpected"
    case TypeDiffers(table, column, found, expected) => s"$table.$column type differs: $found vs $expected"
    case ColumnDiffers(table, column, aspect) => s"$table.$column ${aspect.description}"
    case PrimaryKeyDiffers(table) => s"$table primary key differs"
    case MissingUniqueKey(table, columns) => s"$table unique key (${columns.mkString(",")}) is missing"
    case UnexpectedUniqueKey(table, columns) => s"$table has unexpected uniqueness (${columns.mkString(",")})"
    case ForeignKeyDiffers(table, columns) => s"$table foreign key ${columns.mkString(",")} differs"
    case UnexpectedForeignKey(table, columns) => s"$table has unexpected foreign key ${columns.mkString(",")}"
  }
}

/** Pure comparison: no JDBC handles or metadata queries. */
private[database] object DatabaseSchemaComparison {

  import DatabaseSchema.*
  import SchemaConflict.*

  def compare(expected: Table, actual: Table): Seq[SchemaConflict] = {
    val table = expected.name
    val actualColumns = actual.columns.map(column => column.name -> column).toMap
    val columnErrors = expected.columns.flatMap { column =>
      actualColumns.get(column.name) match {
        case None => Seq(MissingColumn(table, column.name))
        case Some(found) => compareColumn(table, column, found)
      }
    }
    val extraColumns = (actualColumns.keySet -- expected.columns.map(_.name)).toSeq.sorted.map(UnexpectedColumn(table, _))
    // Primary keys have their own diagnostic, as in the original inspector.
    val missingUnique = (expected.uniqueKeys -- Set(expected.primaryKey) -- actual.uniqueKeys).toSeq.map(MissingUniqueKey(table, _))
    val extraUnique = (actual.uniqueKeys -- expected.uniqueKeys).toSeq.map(UnexpectedUniqueKey(table, _))
    val missingForeign = (expected.foreignKeys -- actual.foreignKeys).toSeq.map(key => ForeignKeyDiffers(table, key.columns))
    val extraForeign = (actual.foreignKeys -- expected.foreignKeys).toSeq.map(key => UnexpectedForeignKey(table, key.columns))
    columnErrors ++ extraColumns ++ Option.when(actual.primaryKey != expected.primaryKey)(PrimaryKeyDiffers(table)) ++
      missingUnique ++ extraUnique ++ missingForeign ++ extraForeign
  }

  private def compareColumn(table: String, expected: Column, actual: Column): Seq[SchemaConflict] = {
    def differs(aspect: ColumnAspect, condition: Boolean) = Option.when(condition)(ColumnDiffers(table, expected.name, aspect))
    Seq(
      Option.when(actual.dataType != expected.dataType || actual.unsigned != expected.unsigned)(
        TypeDiffers(table, expected.name, actual.displayType, expected.displayType)),
      differs(ColumnAspect.Length, expected.size.exists(size => !actual.size.contains(size))),
      differs(ColumnAspect.Nullability, expected.nullable != actual.nullable),
      differs(ColumnAspect.AutoIncrement, expected.autoIncrement != actual.autoIncrement),
      differs(ColumnAspect.Collation, textTypes(expected.dataType) && expected.collation.exists(value => !actual.collation.contains(value))),
      differs(ColumnAspect.TimestampPrecision, timestampTypes(expected.dataType) && actual.timestampPrecision != expected.timestampPrecision),
      differs(ColumnAspect.EnumValues, expected.dataType == "ENUM" && actual.enumDefinition != expected.enumDefinition)
    ).flatten
  }
}
