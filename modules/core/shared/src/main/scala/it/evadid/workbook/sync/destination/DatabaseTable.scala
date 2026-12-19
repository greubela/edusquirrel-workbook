package it.evadid.workbook.sync.destination

case class DatabaseTable(name: String, columns: Seq[DatabaseColumn] = Seq.empty) {
  require(name.matches("[A-Za-z_][A-Za-z0-9_]{0,63}"), "Invalid database table identifier")
}
