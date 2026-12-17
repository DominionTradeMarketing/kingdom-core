#!/usr/bin/env python3
"""Deep-merges one setting from variants.json into a world-gen config file.

    python3 apply_variant.py <variants.json> <label> <config/tectonic.json>
"""
import json
import sys


def merge(base, extra):
    for k, v in extra.items():
        if isinstance(v, dict) and isinstance(base.get(k), dict):
            merge(base[k], v)
        else:
            if k not in base:
                sys.exit(f"error: {k} is not in the config file (wrong name or mod version?)")
            base[k] = v
    return base


def main():
    variants, label, path = sys.argv[1:4]
    v = json.load(open(variants))["variants"][label]
    cfg = json.load(open(path))
    merge(cfg, v.get("tectonic", {}))
    json.dump(cfg, open(path, "w"), indent=2)
    print(f"{label}: {json.dumps(v.get('tectonic', {}))}")


if __name__ == "__main__":
    main()
