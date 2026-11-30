#!/usr/bin/env bash
#
# test-release-artifacts.sh — the self-test of the artefact directory of a
# release (scripts/release/artifacts.sh).
#
# WHY: an artefact directory that quietly ships without its SBOM looks
#      complete — the binaries are there, the checksums match — while the
#      document that says *what is inside the binaries* is missing. That is
#      the kind of gap nobody notices until somebody asks for the supply
#      chain of a build. The case below reproduces exactly that situation:
#      the SBOM of a build carries the version of the *previous* release,
#      because the SBOM is written before the version is bumped.
#
# WHAT IS PROVEN
#   1. an SBOM with the name of the version is copied under that name
#   2. an SBOM with the name of the previous version is still copied — the
#      artefact directory does not lose it
#   3. of several SBOMs the newest one is taken — it is the one of this build
#   4. a directory without any SBOM does not crash and does not claim one
#
# USAGE
#   ./scripts/test-release-artifacts.sh
#
# EXIT CODES
#   0  every case passed
#   1  at least one case failed
#   2  the test itself cannot run (missing script)
#

set -u

SCRIPT_DIR="$(cd -- "$(dirname -- "$0")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/.." && pwd)"
RELEASE_DIR="$REPO_ROOT/scripts/release"

if [ ! -f "$RELEASE_DIR/artifacts.sh" ]; then
  printf 'ERROR: %s is missing.\n' "$RELEASE_DIR/artifacts.sh" >&2
  exit 2
fi

passed=0
failed=0
status=0

ok() {
  passed=$((passed + 1))
  printf '  ok   %s\n' "$1"
}

bad() {
  failed=$((failed + 1))
  status=1
  printf '  FAIL %s\n' "$1"
}

# The functions of the release are needed for the copy of the SBOM.
# shellcheck source=scripts/release/common.sh
. "$RELEASE_DIR/common.sh"
# shellcheck source=scripts/release/artifacts.sh
. "$RELEASE_DIR/artifacts.sh"

WORKDIR="$(mktemp -d "${TMPDIR:-/tmp}/phairplay-artifacts-test.XXXXXX")" || {
  printf 'ERROR: a temporary directory could not be created.\n' >&2
  exit 2
}
cleanup() { rm -rf "$WORKDIR"; }
trap cleanup EXIT

printf 'The self-test of the artefact directory of a release:\n'

# ── 1. the SBOM carries the name of the version ──────────────────────────────
SBOM_DIR="$WORKDIR/case1/sbom"; TARGET="$WORKDIR/case1/artifacts"
mkdir -p "$SBOM_DIR" "$TARGET"
printf '{"bomFormat":"CycloneDX"}\n' > "$SBOM_DIR/phairplay-1.0.0-alpha.9-sbom.cdx.json"
artifacts_copy_sbom "1.0.0-alpha.9" "$TARGET" "$SBOM_DIR" >/dev/null 2>&1
if [ -f "$TARGET/sbom/phairplay-1.0.0-alpha.9-sbom.cdx.json" ]; then
  ok "an SBOM with the name of the version is copied under that name"
else
  bad "an SBOM with the name of the version was NOT copied"
fi

# ── 2. the SBOM carries the name of the previous version ──────────────────────
SBOM_DIR="$WORKDIR/case2/sbom"; TARGET="$WORKDIR/case2/artifacts"
mkdir -p "$SBOM_DIR" "$TARGET"
printf '{"bomFormat":"CycloneDX"}\n' > "$SBOM_DIR/phairplay-1.0.0-alpha.8-sbom.cdx.json"
artifacts_copy_sbom "1.0.0-alpha.9" "$TARGET" "$SBOM_DIR" >/dev/null 2>&1
if [ -f "$TARGET/sbom/phairplay-1.0.0-alpha.9-sbom.cdx.json" ]; then
  ok "an SBOM of the previous version is still copied — the directory does not lose it"
else
  bad "an SBOM of the previous version was LOST — the artefact directory ships without it"
fi

# ── 3. of several SBOMs the newest one is taken ──────────────────────────────
SBOM_DIR="$WORKDIR/case3/sbom"; TARGET="$WORKDIR/case3/artifacts"
mkdir -p "$SBOM_DIR" "$TARGET"
printf 'old\n' > "$SBOM_DIR/phairplay-1.0.0-alpha.7-sbom.cdx.json"
printf 'new\n' > "$SBOM_DIR/phairplay-1.0.0-alpha.8-sbom.cdx.json"
touch -t 202601010000 "$SBOM_DIR/phairplay-1.0.0-alpha.7-sbom.cdx.json"
touch -t 202611300000 "$SBOM_DIR/phairplay-1.0.0-alpha.8-sbom.cdx.json"
artifacts_copy_sbom "1.0.0-alpha.9" "$TARGET" "$SBOM_DIR" >/dev/null 2>&1
if [ "$(cat "$TARGET/sbom/phairplay-1.0.0-alpha.9-sbom.cdx.json" 2>/dev/null)" = "new" ]; then
  ok "of several SBOMs the newest one is taken — it is the one of this build"
else
  bad "the wrong SBOM was copied — the newest one is the one of this build"
fi

# ── 4. no SBOM at all ────────────────────────────────────────────────────────
SBOM_DIR="$WORKDIR/case4/sbom"; TARGET="$WORKDIR/case4/artifacts"
mkdir -p "$SBOM_DIR" "$TARGET"
artifacts_copy_sbom "1.0.0-alpha.9" "$TARGET" "$SBOM_DIR" >/dev/null 2>&1
if [ ! -f "$TARGET/sbom/phairplay-1.0.0-alpha.9-sbom.cdx.json" ]; then
  ok "a directory without any SBOM does not crash and does not claim one"
else
  bad "an SBOM appeared out of nowhere"
fi

printf '\n%d passed, %d failed\n' "$passed" "$failed"
if [ "$failed" -ne 0 ]; then
  printf 'The artefact directory of a release is not complete.\n'
  exit 1
fi
exit 0
