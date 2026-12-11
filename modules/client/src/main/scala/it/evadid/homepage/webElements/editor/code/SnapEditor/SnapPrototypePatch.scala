package it.evadid.homepage.webElements.editor.code.SnapEditor

import scala.scalajs.js

/** Replaces a method on one of Snap's shared prototypes. The original stays on that prototype under a field named by
  * the patch's `key`, so patching again changes nothing and [[restore]] can put it back.
  */
private[SnapEditor] object SnapPrototypePatch:
  def wrap(proto: js.Dynamic, method: String, key: String)(replacement: js.Dynamic => js.Any): Unit =
    val field = originalField(method, key)
    val original = proto.selectDynamic(method)
    if !isOwn(proto, field) && !SnapJs.isAbsent(original) then
      proto.updateDynamic(field)(original)
      proto.updateDynamic(method)(replacement(original))

  def restore(proto: js.Dynamic, method: String, key: String): Unit =
    val field = originalField(method, key)
    if isOwn(proto, field) then
      proto.updateDynamic(method)(proto.selectDynamic(field))
      js.special.delete(proto, field)

  /** Prototypes inherit each other's fields; only the prototype's own field marks its own patch. */
  private def isOwn(proto: js.Dynamic, field: String): Boolean =
    proto.asInstanceOf[js.Object].hasOwnProperty(field)

  private def originalField(method: String, key: String): String = s"__eduOriginal_${key}_$method"
