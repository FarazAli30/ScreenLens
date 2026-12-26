import importlib
import json
import sys


def call(folder, module, function, args_json):
    root = module.split(".")[0]
    for name in [n for n in sys.modules if n == root or n.startswith(root + ".")]:
        del sys.modules[name]
    sys.dont_write_bytecode = True
    sys.path.insert(0, folder)
    try:
        importlib.invalidate_caches()
        result = getattr(importlib.import_module(module), function)(*json.loads(args_json))
        return "" if result is None else str(result)
    finally:
        sys.path.remove(folder)
