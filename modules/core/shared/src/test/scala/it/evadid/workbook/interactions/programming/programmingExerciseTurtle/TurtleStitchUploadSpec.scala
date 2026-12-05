package it.evadid.workbook.interactions.programming.programmingExerciseTurtle

import it.evadid.core.datastructures.language.AppLanguage.{Python, SnapLanguage}
import it.evadid.core.util.crypto.ContentIdentity
import it.evadid.vm.conversion.ProgrammingStateConverter
import it.evadid.vm.conversion.project.{RawProgram, SourceKind}
import it.evadid.workbook.abstractions.{InteractionFormat, StateReference}
import it.evadid.workbook.abstractions.InteractionFormat.TurtleProjectFormat
import it.evadid.workbook.interactions.programming.state.{GdpDeployedData, ProgrammingState, ProgrammingStateSnapStructured}
import munit.FunSuite

/** A TurtleStitch upload ([[TurtleStitchRecreateShapeInteractionLegacy]]) is a Snap state read by the convert pipeline;
  * an upload saved by the version deployed for the GdP course is read as its deployed answer.
  */
class TurtleStitchUploadSpec extends FunSuite {
  private val codec = TurtleProjectFormat.stateSerializer
  private val drawing = ProgrammingState.fromRaw("forward(10)\nleft(90)", Python, TurtleStitchRecreateShapeInteractionLegacy.dependencies).toSnapXml

  test("an upload converts to a Snap state with the upload's libraries, saved as the state") {
    val converted = ProgrammingStateConverter.convert(RawProgram.single(drawing, SourceKind.SnapProject), SnapLanguage,
      TurtleStitchRecreateShapeInteractionLegacy.dependencies).orThrow.state
    assert(converted.isInstanceOf[ProgrammingStateSnapStructured], converted.toString)
    assertEquals(converted.availableDependencies, TurtleStitchRecreateShapeInteractionLegacy.dependencies)
    assertEquals(codec.deserialize(codec.serialize(converted)), converted)
    assert(converted != TurtleStitchRecreateShapeInteractionLegacy.noUpload)
    assertEquals(TurtleStitchRecreateShapeInteractionLegacy("shape", "shape.png").defaultValue, TurtleStitchRecreateShapeInteractionLegacy.noUpload)
  }

  test("an upload the deployed version saved is its deployed answer, converted from its XML, under that version's reference") {
    Seq(ujson.Obj("programXml" -> drawing), ujson.Obj()).foreach { json =>
      val read = codec.deserialize(json.render())
      assert(GdpDeployedData.isDeployed(read), read.toString)
      assertEquals(InteractionFormat.referenceOf(TurtleProjectFormat, read), StateReference(ContentIdentity.key(json)))
      val converted = ProgrammingState.readable(read)
      assert(converted.isInstanceOf[ProgrammingStateSnapStructured], converted.toString)
      // Written again in the current format, it stays the deployed answer.
      assertEquals(codec.deserialize(codec.serialize(read)), read)
    }
    assertEquals(ProgrammingState.readable(codec.deserialize(ujson.Obj("programXml" -> drawing).render())).toBeExpression.expression,
      ProgrammingState.fromRaw(drawing, SnapLanguage, TurtleStitchRecreateShapeInteractionLegacy.dependencies).toBeExpression.expression)
  }
}
