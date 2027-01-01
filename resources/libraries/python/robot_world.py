import json


class RobotWorld:
    """A robot's world and its rules; a command leads to a new world."""
    _steps = [(0, -1), (1, 0), (0, 1), (-1, 0)]

    def __init__(self, x, y, heading, bricks, marks, cubes):
        self.x, self.y, self.heading, self.bricks, self.marks, self.cubes = x, y, heading, bricks, marks, cubes

    @staticmethod
    def of(text):
        return RobotWorld(*_read(text))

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
        return RobotWorld(**{**vars(self), **changes})

    @staticmethod
    def _set(grid, x, y, value):
        return [row[:x] + [value] + row[x + 1:] if number == y else row for number, row in enumerate(grid)]


def _read(text):
    """A robot's world (x, y, heading, bricks, marks, cubes) from a world of Robot Karol Online (JSON) or of the desktop program (.kdw)."""
    try:
        return _desktop(text.split()) if text.strip().startswith("KarolVersion") else _online(json.loads(text))
    except (KeyError, IndexError, TypeError, ValueError) as broken:
        raise ValueError("This is not a world of Robot Karol: " + text) from broken


def _online(world):
    def grid(name):
        saved, rows = world[name], [[0] * world["dimX"] for _ in range(world["dimY"])]
        for y, line in enumerate(saved["data"], saved["offsetY"]):
            for x, field in enumerate(line, saved["offsetX"]):
                rows[y][x] = int(field)
        return rows
    karol = world["karol"]
    heading = ["north", "east", "south", "west"].index(karol["dir"])
    return _checked(karol["x"], karol["y"], heading, grid("bricks"), grid("marks"), grid("blocks"))


def _desktop(words):
    """Version, width, depth, height, x, y and heading (0 south, 1 west, 2 north, 3 east). Then each field, column by column from
    north to south: a letter per level (n nothing, q cube, otherwise a brick) and one for the mark (o none)."""
    width, depth, height, x, y, heading = map(int, words[1:7])

    def grid(value):
        return [[value(words[7 + (column * depth + row) * (height + 1):][:height + 1]) for column in range(width)] for row in range(depth)]
    return _checked(x, y, (heading + 2) % 4, grid(lambda field: sum(level not in "nq" for level in field[:height])),
                    grid(lambda field: int(field[height] != "o")), grid(lambda field: int("q" in field)))


def _checked(x, y, heading, bricks, marks, cubes):
    if not (0 <= y < len(bricks) and 0 <= x < len(bricks[0])):
        raise ValueError("no place for the robot")
    return x, y, heading, bricks, marks, cubes
