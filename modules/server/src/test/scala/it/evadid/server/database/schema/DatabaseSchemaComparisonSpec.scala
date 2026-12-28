package it.evadid.server.database.schema

import munit.FunSuite
import net.sf.jsqlparser.parser.CCJSqlParserUtil
import net.sf.jsqlparser.statement.create.table.CreateTable

class DatabaseSchemaComparisonSpec extends FunSuite {

  import DatabaseSchema.*
  import SchemaConflict.*

  private def schema(sql: String): Table = CCJSqlParserUtil.parse(sql) match {
    case table: CreateTable => fromDefinition(table)
    case other => fail(s"Expected a CREATE TABLE test fixture, got: $other")
  }

  private def differences(expected: Table, actual: Table): Set[SchemaConflict] = DatabaseSchemaComparison.compare(expected, actual).toSet

  private def scripted(name: String): Table = fromScripts(Set(name)).head

  test("script selection accepts only defined table names") {
    val selected = fromScripts(Set("answer_event", "sync_context_id"))
    assertEquals(selected.map(_.name).toSet, Set("answer_event", "sync_context_id"))
    assert(fromScripts(Set.empty).size > selected.size)
    intercept[IllegalArgumentException](fromScripts(Set("not_an_application_table")))
  }

  test("column comparison detects each storage-contract difference") {
    val expected = scripted("sync_context_id")
    val actual = expected.copy(columns = expected.columns.map {
      case column if column.name == "id" => column.copy(dataType = "INT", displayType = "INT", unsigned = false, autoIncrement = false)
      case column if column.name == "program_id" => column.copy(size = Some(12), nullable = true, collation = Some("utf8mb4_general_ci"))
      case column => column
    })
    assertEquals(differences(expected, actual), Set(
      TypeDiffers("sync_context_id", "id", "INT", "BIGINT UNSIGNED"),
      ColumnDiffers("sync_context_id", "id", ColumnAspect.AutoIncrement),
      ColumnDiffers("sync_context_id", "program_id", ColumnAspect.Length),
      ColumnDiffers("sync_context_id", "program_id", ColumnAspect.Nullability),
      ColumnDiffers("sync_context_id", "program_id", ColumnAspect.Collation)))
  }

  test("column and index iteration order does not affect comparison; key column order does") {
    val expected = scripted("answer_event")
    assertEquals(differences(expected, expected.copy(columns = expected.columns.reverse)), Set.empty[SchemaConflict])
    val reversed = expected.copy(uniqueKeys = expected.uniqueKeys.map(_.reverse))
    assertEquals(differences(expected, reversed), Set(
      MissingUniqueKey("answer_event", Seq("sync_id", "event_id")),
      UnexpectedUniqueKey("answer_event", Seq("event_id", "sync_id"))))
  }

  test("missing and extra columns, primary keys and additional uniqueness are diagnosed") {
    val expected = scripted("answer_event")
    val actual = expected.copy(columns = expected.columns.filterNot(_.name == "serialized_data") :+
      expected.columns.head.copy(name = "unexpected"), primaryKey = Seq("event_id"),
      uniqueKeys = expected.uniqueKeys + Seq("sync_id"))
    assertEquals(differences(expected, actual), Set(
      MissingColumn("answer_event", "serialized_data"),
      UnexpectedColumn("answer_event", "unexpected"),
      PrimaryKeyDiffers("answer_event"),
      UnexpectedUniqueKey("answer_event", Seq("sync_id"))))
  }

  test("foreign keys compare referenced columns and actions, independently of constraint names") {
    val expected = scripted("answer_event")
    val actual = expected.copy(foreignKeys = expected.foreignKeys.map(_.copy(onDelete = ReferentialRule.Restrict)))
    assertEquals(differences(expected, actual), Set(
      ForeignKeyDiffers("answer_event", Seq("sync_id")), UnexpectedForeignKey("answer_event", Seq("sync_id"))))
    val restrict = schema("CREATE TABLE child (id INT PRIMARY KEY, parent_id INT, CONSTRAINT first_name FOREIGN KEY (parent_id) REFERENCES parent(id))")
    val noAction = schema("CREATE TABLE child (id INTEGER PRIMARY KEY, parent_id INTEGER, CONSTRAINT other_name FOREIGN KEY (parent_id) REFERENCES parent(id) ON DELETE NO ACTION ON UPDATE RESTRICT)")
    assertEquals(differences(restrict, noAction), Set.empty[SchemaConflict])
  }

  test("composite foreign keys preserve local and referenced column order") {
    val expected = schema("CREATE TABLE child (id INT PRIMARY KEY, a INT, b INT, FOREIGN KEY (a,b) REFERENCES parent(x,y) ON UPDATE CASCADE)")
    val actual = expected.copy(foreignKeys = expected.foreignKeys.map(key => key.copy(referencedColumns = key.referencedColumns.reverse)))
    assertEquals(differences(expected, actual), Set(
      ForeignKeyDiffers("child", Seq("a", "b")), UnexpectedForeignKey("child", Seq("a", "b"))))
  }

  test("timestamp precision, enum value order and enum literal case are significant") {
    val expected = schema("CREATE TABLE `sample` (id INT PRIMARY KEY, `time` DATETIME(6), status ENUM('Ready','Done'))")
    val actual = schema("CREATE TABLE `sample` (id INT PRIMARY KEY, `time` DATETIME(3), status ENUM('ready','Done'))")
    assertEquals(differences(expected, actual), Set(
      ColumnDiffers("sample", "time", ColumnAspect.TimestampPrecision), ColumnDiffers("sample", "status", ColumnAspect.EnumValues)))
    assertEquals(normalizeEnum("enum('Ready','Done')"), expected.columns.find(_.name == "status").get.enumDefinition.get)
    val reordered = schema("CREATE TABLE `sample` (id INT PRIMARY KEY, `time` DATETIME(6), status ENUM('Done','Ready'))")
    assertEquals(differences(expected, reordered), Set(ColumnDiffers("sample", "status", ColumnAspect.EnumValues)))
  }

  test("column collation overrides the table default; unspecified collation is not imposed") {
    val expected = schema("CREATE TABLE `sample` (id INT PRIMARY KEY, label VARCHAR(12) COLLATE ascii_bin) COLLATE utf8mb4_bin")
    assertEquals(expected.columns.find(_.name == "label").get.collation, Some("ascii_bin"))
    val unspecified = schema("CREATE TABLE `sample` (id INT PRIMARY KEY, label VARCHAR(12))")
    assertEquals(differences(unspecified, expected), Set.empty[SchemaConflict])
  }
}
