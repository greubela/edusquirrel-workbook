package it.evadid.workbook.content

import munit.FunSuite

class SiteRouteSpec extends FunSuite {
  private val workbookIds = DigitalWorkbookCatalog.entries.filter(_.native.nonEmpty).map(_.id) :+ SiteRoute.DesignWorkbook
  private val workbookPages = workbookIds.map(SiteRoute.Workbook(_))
  private val routes = Seq(SiteRoute.Catalogue) ++ workbookPages ++ SiteEditor.values.map(SiteRoute.Editor(_)) ++
    SiteTool.values.map(SiteRoute.Tool(_)) :+ SiteRoute.ShapeOfTheDay

  test("every page is found at its own path, with or without the final slash, and opens its workbook") {
    assertEquals(routes.map(_.path).distinct.size, routes.size)
    routes.foreach { route =>
      assertEquals(SiteRoute.parse(route.path), Some(route), route.path)
      assertEquals(SiteRoute.parse(route.path.stripSuffix("/")), Some(route), route.path)
      assertEquals(SiteRoute.resolve(route.path), Right(route))
      assertEquals(route.href, "homepage/" + route.path)
    }
    workbookIds.foreach(id => assert(SiteRoute.workbookFactory(id).nonEmpty, id))
    DigitalWorkbookCatalog.entries.filter(_.native.nonEmpty).foreach(entry => assertEquals(entry.target.href, SiteRoute.Workbook(entry.id).href))
  }

  test("former page folders lead to their page; other paths to the catalogue") {
    assertEquals(SiteRoute.resolve("monksWorkbook/"), Left("workbook/monks/"))
    assertEquals(SiteRoute.resolve("evaEditor"), Left("editor/eva/"))
    SiteRoute.formerFolders.foreach { (folder, route) =>
      assertEquals(SiteRoute.resolve(folder + "/"), Left(route.path))
      assertEquals(SiteRoute.parse(route.path), Some(route))
    }
    Seq("", "workbook/unknown/", "editor/", "editor/unknown/", "tool/review/more/", "app.html")
      .foreach(path => assertEquals(SiteRoute.resolve(path), Left(SiteRoute.Catalogue.path), path))
  }

  test("the class overview's address names a catalogue workbook that its page opens again") {
    DigitalWorkbookCatalog.entries.flatMap(entry => entry.native.map(native => entry -> native.factory().createEverything.loadedWorkbook.workbookId))
      .foreach { (entry, workbookId) =>
        val href = ClassOverviewAddress.href(workbookId)
        assert(href.exists(_.startsWith(SiteRoute.Tool(SiteTool.ClassOverview).href + "?")), entry.id)
        val query = href.toSeq.flatMap(_.dropWhile(_ != '?').drop(1).split('&')).map(_.split("=", 2)).collect { case Array(k, v) => k -> v }.toMap
        val opened = ClassOverviewAddress.workbook(query.get).map(_.createEverything.loadedWorkbook.workbookId)
        assertEquals(opened, Some(workbookId), entry.id)
      }
  }
}
