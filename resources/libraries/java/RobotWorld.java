/** A robot's world and its rules; a command leads to a new world. */
class RobotWorld {
    private static final int[][] STEPS = {{0, -1}, {1, 0}, {0, 1}, {-1, 0}};
    final int x, y, heading;
    final int[][] bricks, marks, cubes;

    RobotWorld(int x, int y, int heading, int[][] bricks, int[][] marks, int[][] cubes) {
        this.x = x; this.y = y; this.heading = heading;
        this.bricks = bricks; this.marks = marks; this.cubes = cubes;
    }

    /** The world after a command; a question leaves it as it is. */
    RobotWorld after(String command) {
        int nextX = x + STEPS[heading][0], nextY = y + STEPS[heading][1];
        switch (command) {
            case "move":
                if (isWall()) throw new IllegalStateException("The robot ran into a wall.");
                if (Math.abs(bricks[nextY][nextX] - bricks[y][x]) > 1) throw new IllegalStateException("The robot cannot climb this height.");
                return new RobotWorld(nextX, nextY, heading, bricks, marks, cubes);
            case "turnLeft": return new RobotWorld(x, y, (heading + 3) % 4, bricks, marks, cubes);
            case "turnRight": return new RobotWorld(x, y, (heading + 1) % 4, bricks, marks, cubes);
            case "putBrick":
                if (isWall()) throw new IllegalStateException("The robot cannot put a brick here.");
                return new RobotWorld(x, y, heading, with(bricks, nextX, nextY, bricks[nextY][nextX] + 1), marks, cubes);
            case "pickUpBrick":
                if (isWall() || !isBrick()) throw new IllegalStateException("There is no brick to pick up.");
                return new RobotWorld(x, y, heading, with(bricks, nextX, nextY, bricks[nextY][nextX] - 1), marks, cubes);
            case "setMark": return new RobotWorld(x, y, heading, bricks, with(marks, x, y, 1), cubes);
            case "removeMark": return new RobotWorld(x, y, heading, bricks, with(marks, x, y, 0), cubes);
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
    static RobotWorld of(String text) {
        try {
            return text.strip().startsWith("KarolVersion") ? new RobotWorld(text.strip().split("\\s+")) : new RobotWorld(text);
        } catch (java.io.IOException | RuntimeException broken) {
            throw new IllegalArgumentException("This is not a world of Robot Karol: " + text, broken);
        }
    }

    /**
     * A .kdw file: version, width, depth, height, x, y and heading (0 south, 1 west, 2 north, 3 east). Then each field, column by
     * column from north to south: a letter per level (n nothing, q cube, otherwise a brick) and one for the mark (o none).
     */
    private RobotWorld(String[] words) {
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

    private RobotWorld(String json) throws java.io.IOException {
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
