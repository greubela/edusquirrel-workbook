"""A window with a picture of the robot's world."""
import atexit
import tkinter

from robot_world import RobotWorld

canvas = None


def show(world):
    global canvas
    if canvas is None:
        window = tkinter.Tk()
        window.title("Robot")
        canvas = tkinter.Canvas(window, width=640, height=480, background="white")
        canvas.pack()
        atexit.register(window.mainloop)
    canvas.delete("all")
    _draw(world)
    canvas.update()


def _draw(world):
    depth, columns = len(world.bricks), len(world.bricks[0])
    highest = max(3, max(map(max, world.bricks))) + 1.8
    size_x, size_y = (columns + depth) * 20 + 8, (columns + depth) * 11 + highest * 9 + 8
    scale = min(640 / size_x, 480 / size_y)
    left, upper_edge = (640 - size_x * scale) / 2, (480 - size_y * scale) / 2

    def shape(color, *points):
        canvas.create_polygon([(left + (4 + (depth + x - y) * 20) * scale, upper_edge + (4 + (x + y) * 11 + (highest - z) * 9) * scale)
                                      for x, y, z in points], fill=color, outline="#343a40")

    def top(x, y, size, z, color):
        shape(color, (x, y, z), (x + size, y, z), (x + size, y + size, z), (x, y + size, z))

    def box(x, y, size, low, high, colors):
        shape(colors[1], (x, y + size, low), (x + size, y + size, low), (x + size, y + size, high), (x, y + size, high))
        shape(colors[2], (x + size, y, low), (x + size, y + size, low), (x + size, y + size, high), (x + size, y, high))
        top(x, y, size, high, colors[0])

    fields = [(x, y) for y in range(depth) for x in range(columns)]
    for x, y in fields:
        top(x, y, 1, 0, "#f8f9fa")
    for x, y in fields:
        count = world.bricks[y][x]
        for level in range(count):
            box(x, y, 1, level, level + 1, ("#ffa8a8", "#fa5252", "#f03e3e"))
        if world.cubes[y][x]:
            box(x, y, 1, 0, 2.4, ("#ced4da", "#868e96", "#212529"))
        if world.marks[y][x]:
            top(x + 0.1, y + 0.1, 0.8, count, "#ffe066")
        if (x, y) == (world.x, world.y):
            dx, dy = RobotWorld._steps[world.heading]
            cx, cy, z = x + 0.5, y + 0.5, count + 1.8
            box(x + 0.2, y + 0.2, 0.6, count, z, ("#74c0fc", "#228be6", "#1c7ed6"))
            shape("#fff3bf", (cx + dx * 0.28, cy + dy * 0.25, z), (cx - dx * 0.1 - dy * 0.18, cy - dy * 0.1 + dx * 0.18, z),
                  (cx - dx * 0.1 + dy * 0.18, cy - dy * 0.1 - dx * 0.18, z))
