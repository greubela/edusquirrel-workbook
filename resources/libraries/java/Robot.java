/** The robot of the workbook: a command changes its world, which RobotWindow shows. */
class Robot {
    private static RobotWorld world = RobotWorld.of(RobotWorlds.START);

    public static void move() { call("move"); }
    public static void turnLeft() { call("turnLeft"); }
    public static void turnRight() { call("turnRight"); }
    public static void putBrick() { call("putBrick"); }
    public static void pickUpBrick() { call("pickUpBrick"); }
    public static void setMark() { call("setMark"); }
    public static void removeMark() { call("removeMark"); }
    public static boolean isWall() { return call("isWall").isWall(); }
    public static boolean isBrick() { return call("isBrick").isBrick(); }
    public static boolean isMark() { RobotWorld world = call("isMark"); return world.marks[world.y][world.x] == 1; }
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

    private static RobotWorld call(String command) {
        world = world.after(command);
        RobotWindow.show(world);
        return world;
    }
}
