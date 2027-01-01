class Turtle {
    // Turtle graphics for running this program on a regular JVM.
    private record Mark(double x1, double y1, double x2, double y2, java.awt.Color color, float width, boolean dot) {}
    private static final java.util.List<Mark> marks = new java.util.concurrent.CopyOnWriteArrayList<>();
    private record Label(double x, double y, String text, java.awt.Color color) {}
    private static final java.util.List<Label> labels = new java.util.concurrent.CopyOnWriteArrayList<>();
    private static double posX = 0;
    private static double posY = 0;
    private static double heading = 0;
    private static boolean penIsDown = true;
    private static java.awt.Color penColor = java.awt.Color.BLACK;
    private static float penWidth = 1;
    private static boolean turtleVisible = true;
    private static int animationSpeed = 3;
    private static javax.swing.JFrame window;

    /** The drawn segments as {x1, y1, x2, y2}, with y pointing up. */
    public static java.util.List<double[]> segments() {
        return marks.stream().filter(mark -> !mark.dot()).map(mark -> new double[] {mark.x1(), mark.y1(), mark.x2(), mark.y2()}).toList();
    }

    private static void moveTo(double x, double y) {
        if (penIsDown) marks.add(new Mark(posX, posY, x, y, penColor, penWidth, false));
        posX = x;
        posY = y;
        repaint();
    }

    private static void move(double distance) {
        double radians = Math.toRadians(heading);
        moveTo(posX + distance * Math.cos(radians), posY + distance * Math.sin(radians));
    }

    public static void circle(double radius, double extent) {
        int steps = 1 + (int) (Math.min(11 + Math.abs(radius) / 6.0, 59.0) * Math.abs(extent) / 360.0);
        circle(radius, extent, steps);
    }

    /** CPython's turtle.circle: chords with a half turn at both ends. */
    public static void circle(double radius, double extent, double stepsValue) {
        if (!Double.isFinite(stepsValue) || stepsValue < 1 || stepsValue > Integer.MAX_VALUE || stepsValue != Math.rint(stepsValue))
            throw new IllegalArgumentException("Circle steps must be a positive integer");
        int steps = (int) stepsValue;
        double turn = extent / steps;
        double length = 2 * radius * Math.sin(Math.toRadians(turn / 2));
        if (radius < 0) { length = -length; turn = -turn; }
        heading += turn / 2;
        for (int step = 0; step < steps; step++) {
            move(length);
            heading += turn;
        }
        heading -= turn / 2;
    }

    private static java.awt.Color parseColor(String value) {
        String name = value.trim().toLowerCase(java.util.Locale.ROOT);
        if (name.matches("#[0-9a-f]{3}"))
            name = "#" + name.charAt(1) + name.charAt(1) + name.charAt(2) + name.charAt(2) + name.charAt(3) + name.charAt(3);
        if (name.matches("#[0-9a-f]{6}")) return java.awt.Color.decode(name);
        return switch (name) {
            case "black" -> java.awt.Color.BLACK;
            case "white" -> java.awt.Color.WHITE;
            case "red" -> java.awt.Color.RED;
            case "green" -> java.awt.Color.GREEN;
            case "blue" -> java.awt.Color.BLUE;
            case "yellow" -> java.awt.Color.YELLOW;
            case "cyan" -> java.awt.Color.CYAN;
            case "magenta" -> java.awt.Color.MAGENTA;
            case "orange" -> new java.awt.Color(255, 165, 0);
            case "purple" -> new java.awt.Color(160, 32, 240);
            case "gray", "grey" -> new java.awt.Color(190, 190, 190);
            default -> throw new IllegalArgumentException("Unsupported turtle color: " + value + "; use #RRGGBB");
        };
    }

    private static void repaint() {
        if (java.awt.GraphicsEnvironment.isHeadless()) return;
        if (window == null) {
            window = new javax.swing.JFrame("Turtle");
            window.setDefaultCloseOperation(javax.swing.JFrame.DISPOSE_ON_CLOSE);
            window.add(new javax.swing.JPanel() {
                @Override
                protected void paintComponent(java.awt.Graphics graphics) {
                    super.paintComponent(graphics);
                    double centerX = getWidth() / 2.0;
                    double centerY = getHeight() / 2.0;
                    java.awt.Graphics2D drawing = (java.awt.Graphics2D) graphics;
                    for (Mark mark : marks) {
                        drawing.setColor(mark.color());
                        drawing.setStroke(new java.awt.BasicStroke(Math.max(0.1f, mark.width()), java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
                        if (mark.dot()) drawing.fill(new java.awt.geom.Ellipse2D.Double(centerX + mark.x1() - mark.width() / 2,
                            centerY - mark.y1() - mark.width() / 2, mark.width(), mark.width()));
                        else drawing.draw(new java.awt.geom.Line2D.Double(centerX + mark.x1(), centerY - mark.y1(), centerX + mark.x2(), centerY - mark.y2()));
                    }
                    for (Label label : labels) {
                        drawing.setColor(label.color());
                        drawing.drawString(label.text(), (float) (centerX + label.x()), (float) (centerY - label.y()));
                    }
                    if (turtleVisible) {
                        double angle = Math.toRadians(heading);
                        java.awt.geom.Path2D turtle = new java.awt.geom.Path2D.Double();
                        turtle.moveTo(centerX + posX + 8 * Math.cos(angle), centerY - posY - 8 * Math.sin(angle));
                        turtle.lineTo(centerX + posX + 6 * Math.cos(angle + 2.5), centerY - posY - 6 * Math.sin(angle + 2.5));
                        turtle.lineTo(centerX + posX + 6 * Math.cos(angle - 2.5), centerY - posY - 6 * Math.sin(angle - 2.5));
                        turtle.closePath();
                        drawing.setColor(penColor);
                        drawing.setStroke(new java.awt.BasicStroke(1));
                        drawing.draw(turtle);
                    }
                }
            });
            window.setSize(800, 600);
            window.setVisible(true);
        }
        window.repaint();
        if (animationSpeed > 0) {
            try { Thread.sleep((11 - animationSpeed) * 4L); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        }
    }

    public static void forward(double distance) {
        move(distance);
    }

    public static void backward(double distance) {
        move(-distance);
    }

    public static void turnLeft(double angle) {
        heading += angle;
    }

    public static void turnRight(double angle) {
        heading -= angle;
    }

    public static void penUp() {
        penIsDown = false;
    }

    public static void penDown() {
        penIsDown = true;
    }

    public static void circle(double radius) {
        circle(radius, 360);
    }

    public static void setPosition(double x, double y) {
        moveTo(x, y);
    }

    public static void setHeading(double angle) {
        heading = angle;
    }

    public static void speed(double value) {
        animationSpeed = value >= 0.5 && value < 10.5 ? (int) Math.rint(value) : 0;
    }

    public static void color(String value) {
        penColor = parseColor(value);
    }

    public static void penSize(double width) {
        penWidth = (float) width;
    }

    public static void home() {
        moveTo(0, 0);
        heading = 0;
    }

    public static void setX(double x) {
        moveTo(x, posY);
    }

    public static void setY(double y) {
        moveTo(posX, y);
    }

    public static double getX() {
        return posX;
    }

    public static double getY() {
        return posY;
    }

    public static void dot(double size) {
        marks.add(new Mark(posX, posY, posX, posY, penColor, (float) size, true));
        repaint();
    }

    public static void showTurtle() {
        turtleVisible = true;
        repaint();
    }

    public static void hideTurtle() {
        turtleVisible = false;
        repaint();
    }

    public static void reset() {
        marks.clear();
        labels.clear();
        posX = 0;
        posY = 0;
        heading = 0;
        penIsDown = true;
        penColor = java.awt.Color.BLACK;
        penWidth = 1;
        turtleVisible = true;
        animationSpeed = 3;
        repaint();
    }

    public static void clear() {
        marks.clear();
        labels.clear();
        repaint();
    }

    public static void write(Object text) {
        labels.add(new Label(posX, posY, String.valueOf(text), penColor));
        repaint();
    }
}
