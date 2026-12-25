import importlib
import json
import sys
import zipfile

_parser = None


def ocr(path, width_px):
    global _parser
    if _parser is None:
        from liteparse import LiteParse
        _parser = LiteParse(ocr_backend="ocria-nano", emit_word_boxes=True)
    words = []
    for page in _parser.parse(path).pages:
        s = width_px / page.width  # LiteParse uses 72 DPI page units
        for item in page.text_items:
            for w in item.words or [item]:
                words.append(dict(t=w.text, x=w.x * s, y=w.y * s, w=w.width * s, h=w.height * s))
    return json.dumps(words)


def plugin(wheel, dest):
    with zipfile.ZipFile(wheel) as z:
        z.extractall(dest)
    if dest not in sys.path:
        sys.path.insert(0, dest)
    importlib.invalidate_caches()
    return importlib.import_module("upper").run("plugin import works")
