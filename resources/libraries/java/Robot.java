/** The robot of the workbook: a command changes its world, which a window shows. */
class Robot {
    /** The start world of the task, as Robot Karol Online saves it; a .kdw file of the desktop program works, too. */
    private static final String START = """
        {"dimX":5,"dimY":10,"height":6,"karol":{"x":0,"y":0,"dir":"south"},"bricks":{"offsetX":-1,"offsetY":-1,"dimX":0,"dimY":0,"data":[]},"marks":{"offsetX":-1,"offsetY":-1,"dimX":0,"dimY":0,"data":[]},"blocks":{"offsetX":-1,"offsetY":-1,"dimX":0,"dimY":0,"data":[]}}
        """;

    /** One field ahead to the north, east, south and west. */
    private static final int[][] STEPS = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};
    private static World world;

    public static void move() { call("move"); }
    public static void turnLeft() { call("turnLeft"); }
    public static void turnRight() { call("turnRight"); }
    public static void putBrick() { call("putBrick"); }
    public static void pickUpBrick() { call("pickUpBrick"); }
    public static void setMark() { call("setMark"); }
    public static void removeMark() { call("removeMark"); }
    public static boolean isWall() { return call("isWall").isWall(); }
    public static boolean isBrick() { return call("isBrick").isBrick(); }
    public static boolean isMark() { World world = call("isMark"); return world.marks[world.y][world.x] == 1; }
    public static boolean isNorth() { return call("isNorth").heading == 0; }
    public static boolean isEast() { return call("isEast").heading == 1; }
    public static boolean isSouth() { return call("isSouth").heading == 2; }
    public static boolean isWest() { return call("isWest").heading == 3; }

    public static void schritt() { move(); }
    public static void linksDrehen() { turnLeft(); }
    public static void rechtsDrehen() { turnRight(); }
    public static void hinlegen() { putBrick(); }
    public static void aufheben() { pickUpBrick(); }
    public static void markeSetzen() { setMark(); }
    public static void markeLoeschen() { removeMark(); }
    public static boolean istWand() { return isWall(); }
    public static boolean istZiegel() { return isBrick(); }
    public static boolean istMarke() { return isMark(); }
    public static boolean istNorden() { return isNorth(); }
    public static boolean istOsten() { return isEast(); }
    public static boolean istSueden() { return isSouth(); }
    public static boolean istWesten() { return isWest(); }

    private static World call(String command) {
        if (world == null) {
            world = World.of(START);
            Window.show(world, true);
        }
        World before = world;
        world = before.after(command);
        Window.show(world, world != before);
        return world;
    }

    /** A robot's world and its rules; a command leads to a new world. It repeats the workbook's rules (RobotWorld), as a downloaded program runs without it. */
    private static class World {
        final int x, y, heading;
        final int[][] bricks, marks, cubes;

        World(int x, int y, int heading, int[][] bricks, int[][] marks, int[][] cubes) {
            this.x = x; this.y = y; this.heading = heading;
            this.bricks = bricks; this.marks = marks; this.cubes = cubes;
        }

        /** The world after a command; a question leaves it as it is. */
        World after(String command) {
            int nextX = x + STEPS[heading][0], nextY = y + STEPS[heading][1];
            switch (command) {
                case "move":
                    if (isWall()) throw new IllegalStateException("The robot ran into a wall.");
                    if (Math.abs(bricks[nextY][nextX] - bricks[y][x]) > 1) throw new IllegalStateException("The robot cannot climb this height.");
                    return new World(nextX, nextY, heading, bricks, marks, cubes);
                case "turnLeft": return new World(x, y, (heading + 3) % 4, bricks, marks, cubes);
                case "turnRight": return new World(x, y, (heading + 1) % 4, bricks, marks, cubes);
                case "putBrick":
                    if (isWall()) throw new IllegalStateException("The robot cannot put a brick here.");
                    return new World(x, y, heading, with(bricks, nextX, nextY, bricks[nextY][nextX] + 1), marks, cubes);
                case "pickUpBrick":
                    if (isWall() || !isBrick()) throw new IllegalStateException("There is no brick to pick up.");
                    return new World(x, y, heading, with(bricks, nextX, nextY, bricks[nextY][nextX] - 1), marks, cubes);
                case "setMark": return new World(x, y, heading, bricks, with(marks, x, y, 1), cubes);
                case "removeMark": return new World(x, y, heading, bricks, with(marks, x, y, 0), cubes);
                default: return this;
            }
        }

        boolean isWall() { return !inside() || cubes[y + STEPS[heading][1]][x + STEPS[heading][0]] == 1; }
        boolean isBrick() { return inside() && bricks[y + STEPS[heading][1]][x + STEPS[heading][0]] > 0; }

        private boolean inside() {
            int nextX = x + STEPS[heading][0], nextY = y + STEPS[heading][1];
            return nextY >= 0 && nextY < bricks.length && nextX >= 0 && nextX < bricks[0].length;
        }

        private static int[][] with(int[][] grid, int x, int y, int value) {
            int[][] changed = grid.clone();
            changed[y] = grid[y].clone();
            changed[y][x] = value;
            return changed;
        }

        /** The world in text, whichever of the two formats it has. */
        static World of(String text) {
            try {
                return text.strip().startsWith("KarolVersion") ? new World(text.strip().split("\\s+")) : new World(text);
            } catch (java.io.IOException | RuntimeException broken) {
                throw new IllegalArgumentException("This is not a world of Robot Karol: " + text, broken);
            }
        }

        /**
         * A .kdw file: version, width, depth, height, x, y and heading (0 south, 1 west, 2 north, 3 east). Then each field, column by
         * column from north to south: a letter per level (n nothing, q cube, otherwise a brick) and one for the mark (o none).
         */
        private World(String[] words) {
            int width = Integer.parseInt(words[1]), depth = Integer.parseInt(words[2]), height = Integer.parseInt(words[3]);
            x = Integer.parseInt(words[4]);
            y = Integer.parseInt(words[5]);
            heading = (Integer.parseInt(words[6]) + 2) % 4;
            bricks = new int[depth][width];
            marks = new int[depth][width];
            cubes = new int[depth][width];
            int next = 7;
            for (int column = 0; column < width; column++) for (int row = 0; row < depth; row++) {
                for (int level = 0; level < height; level++, next++) {
                    if (words[next].equals("q")) cubes[row][column] = 1;
                    else if (!words[next].equals("n")) bricks[row][column]++;
                }
                if (!words[next++].equals("o")) marks[row][column] = 1;
            }
            if (y >= depth || x >= width) throw new IllegalArgumentException("no place for the robot");
        }

        private World(String json) throws java.io.IOException {
            java.util.Map<?, ?> world = (java.util.Map<?, ?>) value(new java.io.StreamTokenizer(new java.io.StringReader(json)));
            java.util.Map<?, ?> karol = (java.util.Map<?, ?>) world.get("karol");
            x = (int) karol.get("x");
            y = (int) karol.get("y");
            heading = java.util.List.of("north", "east", "south", "west").indexOf(karol.get("dir"));
            bricks = grid(world, "bricks");
            marks = grid(world, "marks");
            cubes = grid(world, "blocks");
            if (heading < 0 || x < 0 || y < 0 || y >= bricks.length || x >= bricks[0].length) throw new IllegalArgumentException("no place for the robot");
        }

        /** The grid is saved as the rectangle around its content. */
        private static int[][] grid(java.util.Map<?, ?> world, String name) {
            int[][] grid = new int[(int) world.get("dimY")][(int) world.get("dimX")];
            java.util.Map<?, ?> saved = (java.util.Map<?, ?>) world.get(name);
            int row = (int) saved.get("offsetY");
            for (Object line : (java.util.List<?>) saved.get("data")) {
                int column = (int) saved.get("offsetX");
                for (Object field : (java.util.List<?>) line) grid[row][column++] = field instanceof Integer count ? count : field.equals("true") ? 1 : 0;
                row++;
            }
            return grid;
        }

        /** A JSON value: a Map, a List, an Integer, or a String (also for true and false). */
        private static Object value(java.io.StreamTokenizer json) throws java.io.IOException {
            int token = json.nextToken();
            if (token == java.io.StreamTokenizer.TT_NUMBER) return (int) json.nval;
            if (token == java.io.StreamTokenizer.TT_WORD || token == '"') return json.sval;
            if (token != '[' && token != '{') throw new IllegalArgumentException("unexpected text");
            java.util.List<Object> items = new java.util.ArrayList<>();
            java.util.Map<Object, Object> fields = new java.util.HashMap<>();
            while (json.nextToken() != (token == '[' ? ']' : '}')) {
                if (json.ttype != ',') json.pushBack();
                Object item = value(json);
                if (token == '[') items.add(item);
                else if (json.nextToken() == ':') fields.put(item, value(json));
                else throw new IllegalArgumentException("expected a colon");
            }
            return token == '[' ? items : fields;
        }
    }

    /** A window with a picture of the robot's world. It repeats the workbook's picture (RobotWorldScene), as a downloaded program runs without it. */
    private static class Window {
        /** How long the window shows the start world and each change, in milliseconds. */
        private static final int PAUSE = 300;
        private static javax.swing.JFrame window;
        private static volatile World shown;
        private static double scale, left, upperEdge;

        static void show(World world, boolean changed) {
            shown = world;
            if (java.awt.GraphicsEnvironment.isHeadless()) return;
            if (window == null) open();
            window.repaint();
            if (changed && window.isVisible()) java.util.concurrent.locks.LockSupport.parkNanos(PAUSE * 1_000_000L);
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

        private static void draw(java.awt.Graphics2D picture, World world) {
            int x = world.x, y = world.y, heading = world.heading;
            int[][] bricks = world.bricks, marks = world.marks, cubes = world.cubes;
            int depth = bricks.length, columns = bricks[0].length, highest = 3;
            for (int[] row : bricks) for (int count : row) highest = Math.max(highest, count);
            double sizeX = (columns + depth) * 20 + 8, sizeY = (columns + depth) * 11 + (highest + 1.8) * 9 + 8;
            scale = Math.min(640 / sizeX, 480 / sizeY);
            left = (640 - sizeX * scale) / 2 + (4 + depth * 20) * scale;
            upperEdge = (480 - sizeY * scale) / 2 + (4 + (highest + 1.8) * 9) * scale;
            for (int row = 0; row < depth; row++) for (int column = 0; column < columns; column++) top(picture, column, row, 1, 0, "#f2f2f2");
            for (int row = 0; row < depth; row++) for (int column = 0; column < columns; column++) {
                int count = bricks[row][column];
                for (int level = 0; level < count; level++) box(picture, column, row, 1, level, level + 1, "#f85a5a", "#db0909", "#b80707");
                if (cubes[row][column] == 1) box(picture, column, row, 1, 0, 2.4, "#b8b8b8", "#959595", "#7a7a7a");
                if (marks[row][column] == 1) top(picture, column + 0.1, row + 0.1, 0.8, count, "#e4c26e");
                if (row == y && column == x) {
                    double upper = count + 1.8, centerX = x + 0.5, centerY = y + 0.5;
                    int dx = STEPS[heading][0], dy = STEPS[heading][1];
                    box(picture, x + 0.2, y + 0.2, 0.6, count, upper, "#6464eb", "#1a1ac6", "#1515a5");
                    shape(picture, "#f2e1b8", centerX + dx * 0.28, centerY + dy * 0.25, upper,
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
            picture.setColor(java.awt.Color.decode("#898989"));
            picture.setStroke(new java.awt.BasicStroke((float) (0.6 * scale), java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND));
            picture.draw(polygon);
        }
    }
}
