package it.evadid.workbook.sync.destination

import it.evadid.workbook.support.InMemorySyncDestination
import it.evadid.core.util.io.Serializer
import munit.FunSuite
import scala.concurrent.{ExecutionContext, Future}

class SyncDestinationHandlerForTypeSpec extends FunSuite {
  private given ExecutionContext = ExecutionContext.global

  private val localStorage = SyncDestinationDefinition.LocalStorageSyncDefinition(10000)

  private val integer = Serializer.fromUpickleJson(using upickle.default.readwriter[Int])

  test("fully readable stores do not emit conversion warnings even with more than two records") {
    val destination = InMemorySyncDestination(Map("1" -> "10", "2" -> "20", "3" -> "30"), localStorage)
    destination.forSpecificType(integer, integer).readFullStore.map { values =>
      assertEquals(values, Map(1 -> 10, 2 -> 20, 3 -> 30))
      assertEquals(destination.logger.getOut(), "")
    }
  }

  test("one unreadable record is reported without its key, contents or a compatibility conversion") {
    val destination = InMemorySyncDestination(Map("private-key" -> "private conversation"), localStorage)
    destination.forSpecificType(integer, integer).readFullStore.map { values =>
      assertEquals(values, Map.empty[Int, Int])
      val warning = destination.logger.getOut()
      assert(warning.contains("Ignoring 1 unreadable records out of 1"), warning)
      assert(warning.contains("Recovered from exception by:"), warning)
      assert(!warning.contains("private"))
    }
  }

  test("mixed stores retain valid records and bound warnings independently of rejected payload size") {
    val destination = InMemorySyncDestination(Map("1" -> "10", "2" -> ("private conversation" * 50000), "private-key" -> "30"), localStorage)
    destination.forSpecificType(integer, integer).readFullStore.map { values =>
      assertEquals(values, Map(1 -> 10))
      val warning = destination.logger.getOut()
      assert(warning.contains("Ignoring 2 unreadable records out of 3"))
      assert(warning.length < 5000, "the warning does not grow with the rejected payload")
      assert(!warning.contains("private"))
    }
  }

  test("serialization failures are counted without dumping rejected values and valid writes are retained") {
    val positive = new Serializer[Int] {
      def serialize(value: Int): String = {
        require(value > 0, "private serialization detail")
        integer.serialize(value)
      }

      def deserialize(value: String): Int = integer.deserialize(value)
    }
    val destination = InMemorySyncDestination(Map.empty, localStorage)
    destination.forSpecificType(integer, positive).storeAll(Map(1 -> 10, 2 -> -987654321)).flatMap { _ =>
      Future.successful(destination.values.now()).map { values =>
        assertEquals(values, Map("1" -> "10"))
        val warning = destination.logger.getOut()
        assert(warning.contains("Could not serialize 1 records out of 2"))
        assert(warning.contains("Recovered from exception by:"), warning)
        assert(!warning.contains("private"))
        assert(!warning.contains("-987654321"))
      }
    }
  }
}
