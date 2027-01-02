import time


class Arduino:
    _start = time.monotonic()
    HIGH = 1
    LOW = 0
    INPUT = 0
    OUTPUT = 1
    INPUT_PULLUP = 2
    LED_BUILTIN = 13
    A0 = 14
    A1 = 15
    A2 = 16
    A3 = 17
    A4 = 18
    A5 = 19

    @staticmethod
    def pinMode(pin: int, mode: int) -> None:
        pass

    @staticmethod
    def digitalWrite(pin: int, value: int) -> None:
        pass

    @staticmethod
    def analogWrite(pin: int, value: int) -> None:
        pass

    @staticmethod
    def delay(milliseconds: int) -> None:
        time.sleep(milliseconds / 1000)

    @staticmethod
    def serialBegin(baud: int) -> None:
        pass

    @staticmethod
    def digitalRead(pin: int) -> int:
        return 0

    @staticmethod
    def analogRead(pin: int) -> int:
        return 0

    @staticmethod
    def millis() -> int:
        return int((time.monotonic() - Arduino._start) * 1000)
