import urllib.request


def fetch_text(url: str) -> str:
    """The text behind a URL."""
    return urllib.request.urlopen(url).read().decode("utf-8")
