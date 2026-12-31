package it.evadid.facades

import scala.scalajs.js

/** The one way to adapt Snap: replaces a method on one of Snap's objects (a shared prototype or one editor). The
  * bundled Snap files stay as published; every adaptation is such a patch. The original stays on that object under a
  * field named by the patch's `key`, so patching again changes nothing and [[restore]] can put it back.
  */
private[evadid] object SnapPrototypePatch:
  def wrap(proto: js.Dynamic, method: String, key: String)(replacement: js.Dynamic => js.Any): Unit =
    val field = originalField(method, key)
    val original = proto.selectDynamic(method)
    if !isPatched(proto, method, key) && !js.isUndefined(original) && original != null then
      proto.updateDynamic(field)(original)
      proto.updateDynamic(method)(replacement(original))

  def restore(proto: js.Dynamic, method: String, key: String): Unit =
    val field = originalField(method, key)
    if isPatched(proto, method, key) then
      proto.updateDynamic(method)(proto.selectDynamic(field))
      js.special.delete(proto, field)

  /** Prototypes inherit each other's fields; only the object's own field marks its own patch. */
  def isPatched(proto: js.Dynamic, method: String, key: String): Boolean =
    proto.asInstanceOf[js.Object].hasOwnProperty(originalField(method, key))

  private def originalField(method: String, key: String): String = s"__eduOriginal_${key}_$method"
