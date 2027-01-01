/** A window with a picture of the robot's world. */
class RobotWindow {
    private static final int[][] STEPS = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};
    private static javax.swing.JFrame window;
    private static volatile RobotWorld shown;
    private static double scale, left, upperEdge;

    static void show(RobotWorld world) {
        shown = world;
        if (java.awt.GraphicsEnvironment.isHeadless()) return;
        if (window == null) open();
        window.repaint();
    }

    private static void open() {
        javax.swing.JPanel picture = new javax.swing.JPanel() {
            @Override
            protected void paintComponent(java.awt.Graphics graphics) {
                super.paintComponent(graphics);
                ((java.awt.Graphics2D) graphics).setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
                draw((java.awt.Graphics2D) graphics, shown);
            }
        };
        picture.setPreferredSize(new java.awt.Dimension(640, 480));
        picture.setBackground(java.awt.Color.WHITE);
        window = new javax.swing.JFrame("Robot");
        window.setDefaultCloseOperation(javax.swing.JFrame.DISPOSE_ON_CLOSE);
        window.add(picture);
        window.pack();
        window.setVisible(true);
    }

    private static void draw(java.awt.Graphics2D picture, RobotWorld world) {
        int x = world.x, y = world.y, heading = world.heading;
        int[][] bricks = world.bricks, marks = world.marks, cubes = world.cubes;
        int depth = bricks.length, columns = bricks[0].length, highest = 3;
        for (int[] row : bricks) for (int count : row) highest = Math.max(highest, count);
        double sizeX = (columns + depth) * 20 + 8, sizeY = (columns + depth) * 11 + (highest + 1.8) * 9 + 8;
        scale = Math.min(640 / sizeX, 480 / sizeY);
        left = (640 - sizeX * scale) / 2 + (4 + depth * 20) * scale;
        upperEdge = (480 - sizeY * scale) / 2 + (4 + (highest + 1.8) * 9) * scale;
        for (int row = 0; row < depth; row++) for (int column = 0; column < columns; column++) top(picture, column, row, 1, 0, "#f8f9fa");
        for (int row = 0; row < depth; row++) for (int column = 0; column < columns; column++) {
            int count = bricks[row][column];
            for (int level = 0; level < count; level++) box(picture, column, row, 1, level, level + 1, "#ffa8a8", "#fa5252", "#f03e3e");
            if (cubes[row][column] == 1) box(picture, column, row, 1, 0, 2.4, "#ced4da", "#868e96", "#212529");
            if (marks[row][column] == 1) top(picture, column + 0.1, row + 0.1, 0.8, count, "#ffe066");
            if (row == y && column == x) {
                double upper = count + 1.8, centerX = x + 0.5, centerY = y + 0.5;
                int dx = STEPS[heading][0], dy = STEPS[heading][1];
                box(picture, x + 0.2, y + 0.2, 0.6, count, upper, "#74c0fc", "#228be6", "#1c7ed6");
                shape(picture, "#fff3bf", centerX + dx * 0.28, centerY + dy * 0.25, upper,
                    centerX - dx * 0.1 - dy * 0.18, centerY - dy * 0.1 + dx * 0.18, upper,
                    centerX - dx * 0.1 + dy * 0.18, centerY - dy * 0.1 - dx * 0.18, upper);
            }
        }
    }

    private static void box(java.awt.Graphics2D picture, double x, double y, double size, double bottom, double upper, String top, String south, String east) {
        shape(picture, south, x, y + size, bottom, x + size, y + size, bottom, x + size, y + size, upper, x, y + size, upper);
        shape(picture, east, x + size, y, bottom, x + size, y + size, bottom, x + size, y + size, upper, x + size, y, upper);
        top(picture, x, y, size, upper, top);
    }

    private static void top(java.awt.Graphics2D picture, double x, double y, double size, double z, String color) {
        shape(picture, color, x, y, z, x + size, y, z, x + size, y + size, z, x, y + size, z);
    }

    /** A polygon through points given as x, y and height. */
    private static void shape(java.awt.Graphics2D picture, String color, double... points) {
        java.awt.Polygon polygon = new java.awt.Polygon();
        for (int i = 0; i < points.length / 3; i++) {
            double x = points[3 * i], y = points[3 * i + 1], z = points[3 * i + 2];
            polygon.addPoint((int) Math.round(left + (x - y) * 20 * scale), (int) Math.round(upperEdge + ((x + y) * 11 - z * 9) * scale));
        }
        picture.setColor(java.awt.Color.decode(color));
        picture.fill(polygon);
        picture.setColor(java.awt.Color.decode("#343a40"));
        picture.draw(polygon);
    }
}
