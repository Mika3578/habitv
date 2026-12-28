#!/usr/bin/env bash
# Verify macOS jpackage installer outputs before CI artifact upload.
# Usage: verify-macos-installer-artifact.sh <installer-dir>
set -euo pipefail

if [[ $# -ne 1 ]]; then
	echo "usage: $0 <installer-dir>" >&2
	exit 1
fi

installer_dir=$1

if [[ ! -d "$installer_dir" ]]; then
	echo "error: installer directory missing: $installer_dir" >&2
	exit 1
fi

shopt -s nullglob
dmg_files=("$installer_dir"/*.dmg)
shopt -u nullglob

if [[ ${#dmg_files[@]} -lt 1 ]]; then
	echo "error: expected at least one .dmg under $installer_dir" >&2
	ls -la "$installer_dir" >&2 || true
	exit 1
fi

if [[ ${#dmg_files[@]} -gt 1 ]]; then
	echo "warning: multiple .dmg files found; verifying all" >&2
fi

for dmg in "${dmg_files[@]}"; do
	echo "Verifying $(basename "$dmg")"
	if [[ ! -f "$dmg" ]]; then
		echo "error: not a regular file: $dmg" >&2
		exit 1
	fi
	size=$(wc -c <"$dmg" | tr -d ' ')
	if [[ "$size" -le 0 ]]; then
		echo "error: empty package: $dmg" >&2
		exit 1
	fi
	# UDIF images store the "koly" trailer magic 512 bytes from EOF.
	if [[ "$size" -lt 512 ]]; then
		echo "error: package too small to be a DMG: $dmg ($size bytes)" >&2
		exit 1
	fi
	# Compare raw four bytes via od to avoid locale/encoding issues.
	trailer_hex=$(tail -c 512 "$dmg" | head -c 4 | od -An -tx1 | tr -d ' \n')
	if [[ "$trailer_hex" != "6b6f6c79" ]]; then
		echo "error: not a UDIF DMG (missing koly trailer): $dmg" >&2
		exit 1
	fi
done

echo "macOS installer verification OK (${#dmg_files[@]} package(s))"
exit 0
