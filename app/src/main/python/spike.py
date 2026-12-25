import importlib
import json
import sys
import time
import zipfile

_parsers = {}


def ocr(path, width_px):
    from liteparse import LiteParse
    report, result = [], []
    for dpi in (72, 108, 150):
        if dpi not in _parsers:
            _parsers[dpi] = LiteParse(ocr_backend="ocria-nano", emit_word_boxes=True, dpi=dpi)
        start = time.time()
        pages = _parsers[dpi].parse(path).pages
        ms = int((time.time() - start) * 1000)
        words = []
        for page in pages:
            s = width_px / page.width
            for item in page.text_items:
                for w in item.words or [item]:
                    words.append(dict(t=w.text, x=w.x * s, y=w.y * s, w=w.width * s, h=w.height * s))
        report.append(f"[{dpi}dpi {ms}ms {len(words)}w]")
        result = words
    result += [dict(t=r, x=0, y=0, w=0, h=0) for r in report]
    return json.dumps(result)


def plugin(wheel, dest):
    with zipfile.ZipFile(wheel) as z:
        z.extractall(dest)
    if dest not in sys.path:
        sys.path.insert(0, dest)
    importlib.invalidate_caches()
    return importlib.import_module("upper").run("plugin import works")
