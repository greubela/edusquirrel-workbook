import json


class Robot:
    """The robot of the workbook: a command changes its world, which a window shows."""
    # The start world of the task, as Robot Karol Online saves it; a .kdw file of the desktop program works, too.
    __START = """
{"dimX":5,"dimY":10,"height":6,"karol":{"x":0,"y":0,"dir":"south"},"bricks":{"offsetX":-1,"offsetY":-1,"dimX":0,"dimY":0,"data":[]},"marks":{"offsetX":-1,"offsetY":-1,"dimX":0,"dimY":0,"data":[]},"blocks":{"offsetX":-1,"offsetY":-1,"dimX":0,"dimY":0,"data":[]}}
"""
    __world = None

    @staticmethod
    def move() -> None:
        Robot.__call("move")

    @staticmethod
    def turn_left() -> None:
        Robot.__call("turn_left")

    @staticmethod
    def turn_right() -> None:
        Robot.__call("turn_right")

    @staticmethod
    def put_brick() -> None:
        Robot.__call("put_brick")

    @staticmethod
    def pick_up_brick() -> None:
        Robot.__call("pick_up_brick")

    @staticmethod
    def set_mark() -> None:
        Robot.__call("set_mark")

    @staticmethod
    def remove_mark() -> None:
        Robot.__call("remove_mark")

    @staticmethod
    def is_wall() -> bool:
        return Robot.__call("is_wall").is_wall()

    @staticmethod
    def is_brick() -> bool:
        return Robot.__call("is_brick").is_brick()

    @staticmethod
    def is_mark() -> bool:
        return Robot.__call("is_mark").is_mark()

    @staticmethod
    def is_north() -> bool:
        return Robot.__call("is_north").heading == 0

    @staticmethod
    def is_east() -> bool:
        return Robot.__call("is_east").heading == 1

    @staticmethod
    def is_south() -> bool:
        return Robot.__call("is_south").heading == 2

    @staticmethod
    def is_west() -> bool:
        return Robot.__call("is_west").heading == 3

    @staticmethod
    def schritt() -> None:
        Robot.move()

    @staticmethod
    def links_drehen() -> None:
        Robot.turn_left()

    @staticmethod
    def rechts_drehen() -> None:
        Robot.turn_right()

    @staticmethod
    def hinlegen() -> None:
        Robot.put_brick()

    @staticmethod
    def aufheben() -> None:
        Robot.pick_up_brick()

    @staticmethod
    def marke_setzen() -> None:
        Robot.set_mark()

    @staticmethod
    def marke_loeschen() -> None:
        Robot.remove_mark()

    @staticmethod
    def ist_wand() -> bool:
        return Robot.is_wall()

    @staticmethod
    def ist_ziegel() -> bool:
        return Robot.is_brick()

    @staticmethod
    def ist_marke() -> bool:
        return Robot.is_mark()

    @staticmethod
    def ist_norden() -> bool:
        return Robot.is_north()

    @staticmethod
    def ist_osten() -> bool:
        return Robot.is_east()

    @staticmethod
    def ist_sueden() -> bool:
        return Robot.is_south()

    @staticmethod
    def ist_westen() -> bool:
        return Robot.is_west()

    @staticmethod
    def __call(command):
        if Robot.__world is None:
            Robot.__world = _World.of(Robot.__START)
            _Window.show(Robot.__world, True)
        before = Robot.__world
        Robot.__world = before.after(command)
        _Window.show(Robot.__world, Robot.__world is not before)
        return Robot.__world


class _World:
    """A robot's world and its rules; a command leads to a new world.
    It repeats the workbook's rules (RobotWorld), as a downloaded program runs without it."""
    _steps = [(0, -1), (1, 0), (0, 1), (-1, 0)]

    def __init__(self, x, y, heading, bricks, marks, cubes):
        self.x, self.y, self.heading, self.bricks, self.marks, self.cubes = x, y, heading, bricks, marks, cubes

    @staticmethod
    def of(text):
        return _World(*_World._read(text))

    def after(self, command):
        """The world after a command; a question leaves it as it is."""
        x, y = self._ahead()
        if command == "move":
            if self.is_wall():
                raise RuntimeError("The robot ran into a wall.")
            if abs(self.bricks[y][x] - self.bricks[self.y][self.x]) > 1:
                raise RuntimeError("The robot cannot climb this height.")
            return self._with(x=x, y=y)
        if command == "turn_left":
            return self._with(heading=(self.heading + 3) % 4)
        if command == "turn_right":
            return self._with(heading=(self.heading + 1) % 4)
        if command == "put_brick":
            if self.is_wall():
                raise RuntimeError("The robot cannot put a brick here.")
            return self._with(bricks=self._set(self.bricks, x, y, self.bricks[y][x] + 1))
        if command == "pick_up_brick":
            if self.is_wall() or not self.is_brick():
                raise RuntimeError("There is no brick to pick up.")
            return self._with(bricks=self._set(self.bricks, x, y, self.bricks[y][x] - 1))
        if command in ("set_mark", "remove_mark"):
            return self._with(marks=self._set(self.marks, self.x, self.y, int(command == "set_mark")))
        return self

    def is_wall(self):
        x, y = self._ahead()
        return not self._inside(x, y) or self.cubes[y][x] == 1

    def is_brick(self):
        x, y = self._ahead()
        return self._inside(x, y) and self.bricks[y][x] > 0

    def is_mark(self):
        return self.marks[self.y][self.x] == 1

    def _ahead(self):
        dx, dy = self._steps[self.heading]
        return self.x + dx, self.y + dy

    def _inside(self, x, y):
        return 0 <= y < len(self.bricks) and 0 <= x < len(self.bricks[0])

    def _with(self, **changes):
        return _World(**{**vars(self), **changes})

    @staticmethod
    def _set(grid, x, y, value):
        return [row[:x] + [value] + row[x + 1:] if number == y else row for number, row in enumerate(grid)]

    @staticmethod
    def _read(text):
        """A robot's world (x, y, heading, bricks, marks, cubes) from a world of Robot Karol Online (JSON) or of the desktop program (.kdw)."""
        try:
            return _World._desktop(text.split()) if text.strip().startswith("KarolVersion") else _World._online(json.loads(text))
        except (KeyError, IndexError, TypeError, ValueError) as broken:
            raise ValueError("This is not a world of Robot Karol: " + text) from broken

    @staticmethod
    def _online(world):
        def grid(name):
            saved, rows = world[name], [[0] * world["dimX"] for _ in range(world["dimY"])]
            for y, line in enumerate(saved["data"], saved["offsetY"]):
                for x, field in enumerate(line, saved["offsetX"]):
                    rows[y][x] = int(field)
            return rows
        karol = world["karol"]
        heading = ["north", "east", "south", "west"].index(karol["dir"])
        return _World._checked(karol["x"], karol["y"], heading, grid("bricks"), grid("marks"), grid("blocks"))

    @staticmethod
    def _desktop(words):
        """Version, width, depth, height, x, y and heading (0 south, 1 west, 2 north, 3 east). Then each field, column by column from
        north to south: a letter per level (n nothing, q cube, otherwise a brick) and one for the mark (o none)."""
        width, depth, height, x, y, heading = map(int, words[1:7])

        def grid(value):
            return [[value(words[7 + (column * depth + row) * (height + 1):][:height + 1]) for column in range(width)] for row in range(depth)]
        return _World._checked(x, y, (heading + 2) % 4, grid(lambda field: sum(level not in "nq" for level in field[:height])),
                               grid(lambda field: int(field[height] != "o")), grid(lambda field: int("q" in field)))

    @staticmethod
    def _checked(x, y, heading, bricks, marks, cubes):
        if not (0 <= y < len(bricks) and 0 <= x < len(bricks[0])):
            raise ValueError("no place for the robot")
        return x, y, heading, bricks, marks, cubes


class _Window:
    """A window with a picture of the robot's world.
    It repeats the workbook's picture (RobotWorldScene), as a downloaded program runs without it."""
    # How long the window shows the start world and each change, in milliseconds.
    _pause = 300
    _canvas = None
    _gone = False

    @staticmethod
    def show(world, changed):
        if _Window._gone:
            return
        try:
            import tkinter
        except ImportError:
            # This Python has no windows: the program runs on without one.
            _Window._gone = True
            return
        try:
            if _Window._canvas is None:
                _Window._open()
            _Window._canvas.delete("all")
            _Window._draw(world)
            _Window._canvas.update()
            if changed:
                _Window._canvas.after(_Window._pause)
        except tkinter.TclError:
            # There is no screen, or someone closed the window: the program runs on without it.
            _Window._gone = True

    @staticmethod
    def _open():
        import atexit
        import tkinter
        window = tkinter.Tk()
        window.title("Robot")
        _Window._canvas = tkinter.Canvas(window, width=640, height=480, background="white")
        _Window._canvas.pack()
        atexit.register(window.mainloop)

    @staticmethod
    def _draw(world):
        depth, columns = len(world.bricks), len(world.bricks[0])
        highest = max(3, max(map(max, world.bricks))) + 1.8
        size_x, size_y = (columns + depth) * 20 + 8, (columns + depth) * 11 + highest * 9 + 8
        scale = min(640 / size_x, 480 / size_y)
        left, upper_edge = (640 - size_x * scale) / 2, (480 - size_y * scale) / 2

        def shape(color, *points):
            corners = [(left + (4 + (depth + x - y) * 20) * scale, upper_edge + (4 + (x + y) * 11 + (highest - z) * 9) * scale)
                       for x, y, z in points]
            _Window._canvas.create_polygon(corners, fill=color, outline="#898989", width=0.6 * scale, joinstyle="round")

        def top(x, y, size, z, color):
            shape(color, (x, y, z), (x + size, y, z), (x + size, y + size, z), (x, y + size, z))

        def box(x, y, size, low, high, colors):
            shape(colors[1], (x, y + size, low), (x + size, y + size, low), (x + size, y + size, high), (x, y + size, high))
            shape(colors[2], (x + size, y, low), (x + size, y + size, low), (x + size, y + size, high), (x + size, y, high))
            top(x, y, size, high, colors[0])

        fields = [(x, y) for y in range(depth) for x in range(columns)]
        for x, y in fields:
            top(x, y, 1, 0, "#f2f2f2")
        for x, y in fields:
            count = world.bricks[y][x]
            for level in range(count):
                box(x, y, 1, level, level + 1, ("#f85a5a", "#db0909", "#b80707"))
            if world.cubes[y][x]:
                box(x, y, 1, 0, 2.4, ("#b8b8b8", "#959595", "#7a7a7a"))
            if world.marks[y][x]:
                top(x + 0.1, y + 0.1, 0.8, count, "#e4c26e")
            if (x, y) == (world.x, world.y):
                dx, dy = _World._steps[world.heading]
                cx, cy, z = x + 0.5, y + 0.5, count + 1.8
                box(x + 0.2, y + 0.2, 0.6, count, z, ("#6464eb", "#1a1ac6", "#1515a5"))
                shape("#f2e1b8", (cx + dx * 0.28, cy + dy * 0.25, z), (cx - dx * 0.1 - dy * 0.18, cy - dy * 0.1 + dx * 0.18, z),
                      (cx - dx * 0.1 + dy * 0.18, cy - dy * 0.1 - dx * 0.18, z))
