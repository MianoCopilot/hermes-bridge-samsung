import argparse
import json
import sys
from .client import BridgeClient, BridgeError


def main():
    parser = argparse.ArgumentParser(prog="hermes-bridge")
    parser.add_argument("command", choices=["health", "device", "battery"])
    args = parser.parse_args()
    try:
        result = getattr(BridgeClient(), args.command)()
        print(json.dumps(result, indent=2, ensure_ascii=False))
    except BridgeError as exc:
        print(f"hermes-bridge: {exc}", file=sys.stderr)
        raise SystemExit(2)


if __name__ == "__main__":
    main()
