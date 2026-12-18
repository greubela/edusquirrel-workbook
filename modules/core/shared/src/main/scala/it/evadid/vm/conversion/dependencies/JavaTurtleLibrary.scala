package it.evadid.vm.conversion.dependencies

import it.evadid.vm.modules.TurtleFunctionality
import it.evadid.vm.conversion.intrinsics.TurtleIntrinsics
import it.evadid.vm.conversion.layer.SourceText.indent
import it.evadid.core.datastructures.language.AppLanguage.English
import it.evadid.vm.code.defining.BeDefineFunction
import it.evadid.vm.naming.NamingStyle
import it.evadid.vm.types.BeDataType

/** The Java `Turtle` class that lets printed Java programs run on a regular JVM.
  *
  * Its static methods are generated from the shared turtle signatures, so they match the calls the
  * Java printer emits (`Turtle.forward(…)`). Movement follows Python's turtle: heading 0 points
  * right, positive angles turn left and y points up. Segments are drawn in a Swing window unless the
  * JVM is headless; `segments()` returns them as `{x1, y1, x2, y2}`.
  */
private[vm] object JavaTurtleLibrary {
  /** The Java name of a turtle method, as printed in calls and declared in the library class. */
  def methodName(method: BeDefineFunction): String = TurtleIntrinsics.javaName(TurtleFunctionality.operationOf(method))

  private def javaType(dataType: BeDataType): String =
    if dataType == BeDataType.Boolean then "boolean" else if dataType == BeDataType.String then "String"
    else if dataType == BeDataType.AnyType then "Object" else "double"

  /** Statements for the turtle methods that move or turn; the others only change settings. */
  private def body(method: BeDefineFunction): String = {
    val inputs = method.inputs.map(_.name.getNameIn(English, NamingStyle.CamelCase))
    method.universalName match {
      case "forward" => s"move(${inputs.head});"
      case "backward" => s"move(-${inputs.head});"
      case "left" => s"heading += ${inputs.head};"
      case "right" => s"heading -= ${inputs.head};"
      case "pen_up" => "penIsDown = false;"
      case "pen_down" => "penIsDown = true;"
      case "goto" => s"moveTo(${inputs(0)}, ${inputs(1)});"
      case "setx" => s"moveTo(${inputs.head}, posY);"
      case "sety" => s"moveTo(posX, ${inputs.head});"
      case "xcor" => "return posX;"
      case "ycor" => "return posY;"
      case "setheading" => s"heading = ${inputs.head};"
      case "home" => "moveTo(0, 0);\n    heading = 0;"
      case "circle" => s"circle(${inputs.head}, 360);"
      case "color" => s"penColor = parseColor(${inputs.head});"
      case "pensize" => s"penWidth = (float) ${inputs.head};"
      case "dot" => s"marks.add(new Mark(posX, posY, posX, posY, penColor, (float) ${inputs.head}, true));\n    repaint();"
      case "showturtle" => "turtleVisible = true;\n    repaint();"
      case "hideturtle" => "turtleVisible = false;\n    repaint();"
      case "speed" => s"animationSpeed = ${inputs.head} >= 0.5 && ${inputs.head} < 10.5 ? (int) Math.rint(${inputs.head}) : 0;"
      case "clear" => "marks.clear();\n    labels.clear();\n    repaint();"
      case "write" => s"labels.add(new Label(posX, posY, String.valueOf(${inputs.head}), penColor));\n    repaint();"
      case "reset" => "marks.clear();\n    labels.clear();\n    posX = 0;\n    posY = 0;\n    heading = 0;\n    penIsDown = true;\n    penColor = java.awt.Color.BLACK;\n    penWidth = 1;\n    turtleVisible = true;\n    animationSpeed = 3;\n    repaint();"
      case other => throw IllegalArgumentException(s"No Java turtle implementation for $other")
    }
  }

  private def method(method: BeDefineFunction): String = {
    val parameters = method.inputs.map(input => s"${javaType(input.variableType)} ${input.name.getNameIn(English, NamingStyle.CamelCase)}").mkString(", ")
    val result = method.outputs.map(_.variableType).filter(_ != BeDataType.Unit).fold("void")(javaType)
    s"public static $result ${methodName(method)}($parameters) {\n    ${body(method)}\n}"
  }

  private val support =
    """private record Mark(double x1, double y1, double x2, double y2, java.awt.Color color, float width, boolean dot) {}
      |private static final java.util.List<Mark> marks = new java.util.concurrent.CopyOnWriteArrayList<>();
      |private record Label(double x, double y, String text, java.awt.Color color) {}
      |private static final java.util.List<Label> labels = new java.util.concurrent.CopyOnWriteArrayList<>();
      |private static double posX = 0;
      |private static double posY = 0;
      |private static double heading = 0;
      |private static boolean penIsDown = true;
      |private static java.awt.Color penColor = java.awt.Color.BLACK;
      |private static float penWidth = 1;
      |private static boolean turtleVisible = true;
      |private static int animationSpeed = 3;
      |private static javax.swing.JFrame window;
      |
      |/** The drawn segments as {x1, y1, x2, y2}, with y pointing up. */
      |public static java.util.List<double[]> segments() {
      |    return marks.stream().filter(mark -> !mark.dot()).map(mark -> new double[] {mark.x1(), mark.y1(), mark.x2(), mark.y2()}).toList();
      |}
      |
      |private static void moveTo(double x, double y) {
      |    if (penIsDown) marks.add(new Mark(posX, posY, x, y, penColor, penWidth, false));
      |    posX = x;
      |    posY = y;
      |    repaint();
      |}
      |
      |private static void move(double distance) {
      |    double radians = Math.toRadians(heading);
      |    moveTo(posX + distance * Math.cos(radians), posY + distance * Math.sin(radians));
      |}
      |
      |public static void circle(double radius, double extent) {
      |    int steps = 1 + (int) (Math.min(11 + Math.abs(radius) / 6.0, 59.0) * Math.abs(extent) / 360.0);
      |    circle(radius, extent, steps);
      |}
      |
      |/** CPython's turtle.circle: chords with a half turn at both ends. */
      |public static void circle(double radius, double extent, double stepsValue) {
      |    if (!Double.isFinite(stepsValue) || stepsValue < 1 || stepsValue > Integer.MAX_VALUE || stepsValue != Math.rint(stepsValue))
      |        throw new IllegalArgumentException("Circle steps must be a positive integer");
      |    int steps = (int) stepsValue;
      |    double turn = extent / steps;
      |    double length = 2 * radius * Math.sin(Math.toRadians(turn / 2));
      |    if (radius < 0) { length = -length; turn = -turn; }
      |    heading += turn / 2;
      |    for (int step = 0; step < steps; step++) {
      |        move(length);
      |        heading += turn;
      |    }
      |    heading -= turn / 2;
      |}
      |
      |private static java.awt.Color parseColor(String value) {
      |    String name = value.trim().toLowerCase(java.util.Locale.ROOT);
      |    if (name.matches("#[0-9a-f]{3}"))
      |        name = "#" + name.charAt(1) + name.charAt(1) + name.charAt(2) + name.charAt(2) + name.charAt(3) + name.charAt(3);
      |    if (name.matches("#[0-9a-f]{6}")) return java.awt.Color.decode(name);
      |    return switch (name) {
      |        case "black" -> java.awt.Color.BLACK;
      |        case "white" -> java.awt.Color.WHITE;
      |        case "red" -> java.awt.Color.RED;
      |        case "green" -> java.awt.Color.GREEN;
      |        case "blue" -> java.awt.Color.BLUE;
      |        case "yellow" -> java.awt.Color.YELLOW;
      |        case "cyan" -> java.awt.Color.CYAN;
      |        case "magenta" -> java.awt.Color.MAGENTA;
      |        case "orange" -> new java.awt.Color(255, 165, 0);
      |        case "purple" -> new java.awt.Color(160, 32, 240);
      |        case "gray", "grey" -> new java.awt.Color(190, 190, 190);
      |        default -> throw new IllegalArgumentException("Unsupported turtle color: " + value + "; use #RRGGBB");
      |    };
      |}
      |
      |private static void repaint() {
      |    if (java.awt.GraphicsEnvironment.isHeadless()) return;
      |    if (window == null) {
      |        window = new javax.swing.JFrame("Turtle");
      |        window.setDefaultCloseOperation(javax.swing.JFrame.DISPOSE_ON_CLOSE);
      |        window.add(new javax.swing.JPanel() {
      |            @Override
      |            protected void paintComponent(java.awt.Graphics graphics) {
      |                super.paintComponent(graphics);
      |                double centerX = getWidth() / 2.0;
      |                double centerY = getHeight() / 2.0;
      |                java.awt.Graphics2D drawing = (java.awt.Graphics2D) graphics;
      |                for (Mark mark : marks) {
      |                    drawing.setColor(mark.color());
      |                    drawing.setStroke(new java.awt.BasicStroke(Math.max(0.1f, mark.width()), java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
      |                    if (mark.dot()) drawing.fill(new java.awt.geom.Ellipse2D.Double(centerX + mark.x1() - mark.width() / 2,
      |                        centerY - mark.y1() - mark.width() / 2, mark.width(), mark.width()));
      |                    else drawing.draw(new java.awt.geom.Line2D.Double(centerX + mark.x1(), centerY - mark.y1(), centerX + mark.x2(), centerY - mark.y2()));
      |                }
      |                for (Label label : labels) {
      |                    drawing.setColor(label.color());
      |                    drawing.drawString(label.text(), (float) (centerX + label.x()), (float) (centerY - label.y()));
      |                }
      |                if (turtleVisible) {
      |                    double angle = Math.toRadians(heading);
      |                    java.awt.geom.Path2D turtle = new java.awt.geom.Path2D.Double();
      |                    turtle.moveTo(centerX + posX + 8 * Math.cos(angle), centerY - posY - 8 * Math.sin(angle));
      |                    turtle.lineTo(centerX + posX + 6 * Math.cos(angle + 2.5), centerY - posY - 6 * Math.sin(angle + 2.5));
      |                    turtle.lineTo(centerX + posX + 6 * Math.cos(angle - 2.5), centerY - posY - 6 * Math.sin(angle - 2.5));
      |                    turtle.closePath();
      |                    drawing.setColor(penColor);
      |                    drawing.setStroke(new java.awt.BasicStroke(1));
      |                    drawing.draw(turtle);
      |                }
      |            }
      |        });
      |        window.setSize(800, 600);
      |        window.setVisible(true);
      |    }
      |    window.repaint();
      |    if (animationSpeed > 0) {
      |        try { Thread.sleep((11 - animationSpeed) * 4L); }
      |        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
      |    }
      |}""".stripMargin

  lazy val source: String = withMethods(Nil)

  private def withMethods(extra: Seq[String]): String = {
    val methods = TurtleFunctionality.turtleClass.methods.map(method) ++ extra
    s"class Turtle {\n    // Turtle graphics for running this program on a regular JVM.\n${indent((support +: methods).mkString("\n\n"))}\n}"
  }

  /** The library for a program that leaves the workbook: `source` plus forwarding methods for the turtle
    * spellings the program calls that the class does not declare (the workbook accepts `Turtle.right`,
    * `Turtle.fd`, … as aliases). Kept apart from `source`, which printers and parsers match verbatim.
    */
  def exportSource(calledNames: Set[String]): String = {
    val declared = TurtleFunctionality.turtleClass.methods.map(methodName).toSet
    val aliases = calledNames.toSeq.sorted.filterNot(declared).flatMap { alias =>
      TurtleIntrinsics.named(alias).flatMap(_.definition).map { target =>
        val inputs = target.inputs.map(_.name.getNameIn(English, NamingStyle.CamelCase))
        val parameters = target.inputs.zip(inputs).map((input, name) => s"${javaType(input.variableType)} $name").mkString(", ")
        s"public static void $alias($parameters) {\n    ${methodName(target)}(${inputs.mkString(", ")});\n}"
      }
    }
    withMethods(aliases)
  }
}
