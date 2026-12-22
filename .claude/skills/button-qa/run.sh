#!/bin/bash
# Runs a QA script against a local server on the button_qa database. Never touches production or testbutton.
# Usage: run.sh OUT_DIR SCRIPT.py
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
REPO="$(cd "$HERE/../../.." && pwd)"
[[ $# -eq 2 && -f "$2" ]] || { echo "Usage: $0 OUT_DIR SCRIPT.py" >&2; exit 2; }
SCRIPT="$(realpath "$2")"
mkdir -p "$1/server"
export QA_OUT="$(cd "$1" && pwd)"
TAR="$REPO/build/distributions/button.tar"

# Refuse to test an old build
[[ -f "$TAR" ]] || { echo "No build. Run ./gradlew assemble first." >&2; exit 2; }
if [[ -n "$(find "$REPO/src/main" "$REPO/frontend/src/main" -type f -newer "$TAR" -print -quit)" ]]; then
    echo "Source is newer than the build. Run ./gradlew assemble first." >&2; exit 2
fi
rm -rf "$QA_OUT/server/button"
tar -xf "$TAR" -C "$QA_OUT/server"

# The button role can't create databases, so creating it uses your own local Postgres role
if ! PGPASSWORD=button psql -h 127.0.0.1 -U button -d button_qa -Atc 'select 1' >/dev/null 2>&1; then
    createdb -O button button_qa
fi
DB_USER=button DB_PASSWORD=button DB_NAME=button_qa "$REPO/db/migrate.sh" >"$QA_OUT/migrate.log" 2>&1 ||
    { echo "Migration failed, see $QA_OUT/migrate.log" >&2; exit 1; }

export QA_JAVA="$(cd "$REPO" && (jenv which java 2>/dev/null || command -v java))"
# This Playwright version matches the Chromium in ~/.cache/ms-playwright (revision 1255). uv caches the package.
PYTHONPATH="$HERE" PYTHONDONTWRITEBYTECODE=1 uv run --no-project --quiet --with playwright==1.65.2 python "$SCRIPT"
