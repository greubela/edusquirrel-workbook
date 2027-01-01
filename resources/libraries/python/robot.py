import robot_window
from robot_world import RobotWorld
from robot_worlds import START


class Robot:
    """The robot of the workbook: a command changes its world, which robot_window shows."""
    __world = RobotWorld.of(START)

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
        Robot.__world = Robot.__world.after(command)
        robot_window.show(Robot.__world)
        return Robot.__world
