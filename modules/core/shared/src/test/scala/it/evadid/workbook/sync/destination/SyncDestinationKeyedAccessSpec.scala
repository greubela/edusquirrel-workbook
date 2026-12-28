package it.evadid.workbook.sync.destination

import it.evadid.workbook.support.InMemorySyncDestination
import it.evadid.core.util.io.Serializer
import it.evadid.core.util.error.SerializedException
import munit.FunSuite

import scala.concurrent.{ExecutionContext, Future}

class SyncDestinationKeyedAccessSpec extends FunSuite {
  private val localStorage = SyncDestinationDefinition.LocalStorageSyncDefinition(10000)

  private given ExecutionContext = ExecutionContext.global

  private val integer = Serializer.fromUpickleJson(using upickle.default.readwriter[Int])
  private val positive = new Serializer[Int] {
    def serialize(value: Int): String = {
      require(value > 0, "not positive");
      value.toString
    }

    def deserialize(value: String): Int = value.toInt
  }

  test("key-bound access stores, reads and clears one typed record") {
    val memory = InMemorySyncDestination(Map.empty, localStorage)
    val typed = memory.forSpecificType(integer, integer)
    val slot = typed.forSpecificKey(7)
    assertEquals(slot.forKey, 7)
    for {
      added <- slot.storeValue(42)
      unchanged <- slot.storeValue(42)
      changed <- typed.storeAll(Map(7 -> 43, 8 -> 1))
      read <- slot.readValue
      stored = memory.values.now()
      removed <- typed.clearValue(7)
    } yield {
      assertEquals((added.elementsAdded, unchanged.elementsUnchanged), (Set(7), Set(7)))
      assertEquals((changed.elementsChanged, changed.elementsAdded), (Set(7), Set(8)), "results name the typed keys")
      assertEquals(read, 43)
      assertEquals(stored, Map("7" -> "43", "8" -> "1"))
      assertEquals(removed.elementsRemoved, Set(7))
      assertEquals(memory.values.now(), Map("8" -> "1"))
    }
  }

  test("serialization failures of keys or values and unreadable values fail the typed request") {
    val memory = InMemorySyncDestination(Map("1" -> "not a number"), localStorage)
    val typed = memory.forSpecificType(positive, integer)
    for {
      badKeyStore <- typed.storeElementTyped(-1, 1).failed
      badKeyRead <- typed.readElementTyped(-1).failed
      badKeyClear <- typed.clearValue(-1).failed
      badValue <- typed.readElementTyped(1).failed
      nothing <- memory.forSpecificType(integer, positive).storeAll(Map(1 -> -5)).failed
      empty <- typed.storeAll(Map.empty)
    } yield {
      assert(badKeyStore.getMessage.contains("not positive") || badKeyStore.isInstanceOf[SerializedException], badKeyStore)
      assert(badKeyRead.getMessage.contains("key serialisation failed"), badKeyRead.getMessage)
      assert(badKeyClear.getMessage.contains("Could not remove element"), badKeyClear.getMessage)
      assert(badValue.getMessage.contains("Could not deserialize successfully read value"), badValue.getMessage)
      assert(nothing.getMessage.contains("Could not serialize a single element"), nothing.getMessage)
      assertEquals(empty.elementsStored ++ empty.elementsRemoved, Set.empty[Int])
    }
  }
}
