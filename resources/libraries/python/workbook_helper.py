from typing import Any


def index_of(items: list, value: Any) -> int:
    """The position of the first item equal to value, -1 if there is none."""
    try:
        return items.index(value)
    except ValueError:
        return -1
