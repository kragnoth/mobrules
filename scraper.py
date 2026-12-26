#!/usr/bin/env python3
"""
bundle_java.py

Run from the project root. Recursively finds all .java files and concatenates
them into a single .txt file, each preceded by its relative path and wrapped
in clear BEGIN/END markers.

Usage:
    python bundle_java.py                    # -> java_bundle.txt in cwd
    python bundle_java.py -o all_java.txt    # custom output name
    python bundle_java.py -r src             # only scan ./src
    python bundle_java.py --no-markers       # omit BEGIN/END lines
    python bundle_java.py --list-only        # dry run, just print paths
"""

import argparse
import os
import sys
from pathlib import Path

# Directories to skip while walking.
SKIP_DIRS = {
    ".git", ".svn", ".hg",
    "node_modules", "target", "build", "out", "dist",
    ".gradle", ".idea", ".vscode",
    "__pycache__", ".mvn",
}

# File extensions to include.
JAVA_EXTS = {".java"}


def iter_java_files(root: Path):
    """Yield .java files under root, sorted for deterministic output."""
    matches = []
    for dirpath, dirnames, filenames in os.walk(root):
        # Prune in-place so os.walk doesn't descend into them.
        dirnames[:] = sorted(d for d in dirnames if d not in SKIP_DIRS)
        for fn in sorted(filenames):
            if Path(fn).suffix.lower() in JAVA_EXTS:
                matches.append(Path(dirpath) / fn)
    # Sort by relative path for stable, readable output.
    matches.sort(key=lambda p: str(p.relative_to(root)))
    return matches


def main():
    ap = argparse.ArgumentParser(
        description="Bundle all .java files under a root into one .txt file."
    )
    ap.add_argument(
        "-r", "--root", default=".",
        help="Root directory to scan (default: current directory)",
    )
    ap.add_argument(
        "-o", "--output", default="java_bundle.txt",
        help="Output text file (default: java_bundle.txt)",
    )
    ap.add_argument(
        "--no-markers", action="store_true",
        help="Omit BEGIN/END delimiter lines around each file",
    )
    ap.add_argument(
        "--list-only", action="store_true",
        help="Only list matched files, don't write the bundle",
    )
    args = ap.parse_args()

    root = Path(args.root).resolve()
    if not root.is_dir():
        sys.exit(f"Not a directory: {root}")

    files = iter_java_files(root)
    if not files:
        sys.exit(f"No .java files found under {root}")

    if args.list_only:
        for p in files:
            print(p.relative_to(root))
        print(f"\n{len(files)} file(s).", file=sys.stderr)
        return

    out_path = Path(args.output).resolve()
    written = 0

    with out_path.open("w", encoding="utf-8", newline="\n") as out:
        out.write(f"# Java bundle\n")
        out.write(f"# Root: {root}\n")
        out.write(f"# Files: {len(files)}\n")
        out.write("#" + "=" * 78 + "\n\n")

        for i, path in enumerate(files, 1):
            rel = path.relative_to(root).as_posix()
            try:
                text = path.read_text(encoding="utf-8", errors="replace")
            except OSError as e:
                out.write(f"### FILE {i}/{len(files)}: {rel}\n")
                out.write(f"### ERROR reading file: {e}\n\n")
                continue

            if not args.no_markers:
                out.write("=" * 80 + "\n")
            out.write(f"### FILE {i}/{len(files)}: {rel}\n")
            if not args.no_markers:
                out.write("=" * 80 + "\n")

            # Ensure file ends with newline before the next header.
            out.write(text)
            if not text.endswith("\n"):
                out.write("\n")
            if not args.no_markers:
                out.write(f"### END FILE: {rel}\n")
            out.write("\n")

            written += 1

    print(f"Wrote {out_path} ({written} file(s), {out_path.stat().st_size:,} bytes)")

    # Warn about anything that got pruned so the user isn't surprised.
    skipped = sorted(set(SKIP_DIRS))
    print(f"Skipped dirs: {', '.join(skipped)}", file=sys.stderr)


if __name__ == "__main__":
    main()
