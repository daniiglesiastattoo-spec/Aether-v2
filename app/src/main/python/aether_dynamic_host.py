import os
import sys


def dispatch_from_dir(dynamic_dir: str, request_json: str) -> str:
    if dynamic_dir and dynamic_dir not in sys.path:
        sys.path.insert(0, dynamic_dir)
    import importlib
    entry = importlib.import_module("bridge_entry")
    importlib.reload(entry)
    return entry.dispatch(request_json)
