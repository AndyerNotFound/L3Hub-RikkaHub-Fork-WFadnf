#!/usr/bin/env python3
"""Retry a CI command only when official Maven Central downloads return HTTP 429."""
import re
import subprocess
import sys
import time
from collections.abc import Sequence


# Do not retry arbitrary HTTP failures (or change repositories / dependency pins).
MAVEN_RATE_LIMIT = re.compile(
    r"Could not GET 'https://(?:repo\.maven\.apache\.org/maven2|repo1\.maven\.org/maven2)/[^']+'"
    r"\. Received status code 429 from server:"
)
COMPILATION_FAILURE = re.compile(
    r"^e: |Compilation (?:failed|error)|Execution failed for task '[^']*:[^']*[Cc]ompile"
)
BACKOFF_SECONDS = (30, 60)


def run(command: Sequence[str]) -> int:
    for attempt in range(len(BACKOFF_SECONDS) + 1):
        rate_limited = False
        compilation_failed = False
        with subprocess.Popen(
            command, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
            text=True, encoding="utf-8", errors="replace",
        ) as process:
            assert process.stdout is not None
            for line in process.stdout:
                print(line, end="", flush=True)
                rate_limited |= MAVEN_RATE_LIMIT.search(line) is not None
                compilation_failed |= COMPILATION_FAILURE.search(line) is not None
            status = process.wait()
        if status == 0:
            return 0
        # Signals, compiler failures and non-429 errors must not be hidden by retries.
        if (status < 0 or not rate_limited or compilation_failed
                or attempt == len(BACKOFF_SECONDS)):
            return status if status >= 0 else 128 - status
        delay = BACKOFF_SECONDS[attempt]
        print(f"Maven Central HTTP 429; retry {attempt + 1}/{len(BACKOFF_SECONDS)} "
              f"in {delay}s.", flush=True)
        time.sleep(delay)
    raise AssertionError("unreachable")


def main() -> int:
    if len(sys.argv) < 2:
        print("Usage: retry-maven-download.py COMMAND [ARG ...]", file=sys.stderr)
        return 2
    return run(sys.argv[1:])


if __name__ == "__main__":
    sys.exit(main())
