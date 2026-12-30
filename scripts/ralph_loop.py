#!/usr/bin/env python3
"""Bounded Ralph loop runner driven by unchecked items in ROADMAP.md.

Reads ROADMAP.md, extracts the next unchecked `- [ ]` task, and runs a configured
command (or prints the exact prompt in --dry-run mode) up to --max-iterations.

Usage:
    python3 scripts/ralph_loop.py --dry-run
    python3 scripts/ralph_loop.py --max-iterations 5 --cmd "agy -p {prompt}"
"""

from __future__ import annotations

import argparse
import re
import shlex
import subprocess
import sys
from pathlib import Path

TASK_RE = re.compile(r"^- \[ \] (.+)$", re.MULTILINE)


def next_task(roadmap_path: Path) -> str | None:
    text = roadmap_path.read_text(encoding="utf-8")
    match = TASK_RE.search(text)
    return match.group(1).strip() if match else None


def build_prompt(task: str) -> str:
    return (
        f"Read ROADMAP.md and docs/specs/11-architecture-standards.md. "
        f"Implement the following task cleanly: {task}. "
        f"Run relevant tests, check off the item in ROADMAP.md, commit, and push only if tests pass. "
        f"If you discover follow-up work, append it under '## Proposed' in ROADMAP.md instead of executing it immediately."
    )


def main() -> int:
    parser = argparse.ArgumentParser(description="Bounded ROADMAP-driven Ralph loop.")
    parser.add_argument("--roadmap", default="ROADMAP.md", help="Path to ROADMAP.md")
    parser.add_argument("--max-iterations", type=int, default=3, help="Hard cap on iterations")
    parser.add_argument("--cmd", default="", help="Command template containing {prompt}")
    parser.add_argument("--dry-run", action="store_true", help="Print next prompt without executing")
    args = parser.parse_args()

    roadmap_path = Path(args.roadmap)
    if not roadmap_path.exists():
        print(f"[ralph-loop] Error: {roadmap_path} not found.", file=sys.stderr)
        return 1

    for iteration in range(1, args.max_iterations + 1):
        task = next_task(roadmap_path)
        if not task:
            print("[ralph-loop] No unchecked tasks remain in ROADMAP.md. Done!")
            return 0

        prompt = build_prompt(task)
        print(f"[ralph-loop] Iteration {iteration}/{args.max_iterations}: {task}")

        if args.dry_run or not args.cmd:
            print(f"[ralph-loop] Prompt:\n  {prompt}")
            return 0

        cmd_str = args.cmd.replace("{prompt}", shlex.quote(prompt))
        result = subprocess.run(cmd_str, shell=True)
        if result.returncode != 0:
            print(f"[ralph-loop] Command exited with {result.returncode}. Stopping safely.", file=sys.stderr)
            return result.returncode

    print("[ralph-loop] Reached --max-iterations limit.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
