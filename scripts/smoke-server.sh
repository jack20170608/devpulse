#!/usr/bin/env bash

set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
JAR="${DEVPULSE_SERVER_JAR:-$SCRIPT_DIR/devpulse-cli/target/devpulse.jar}"
PORT="${DEVPULSE_SMOKE_PORT:-}"

usage() {
	cat <<'USAGE'
Usage: bash scripts/smoke-server.sh

Build the CLI if needed, start ServerMain with an isolated server.conf, check
/api/health, stop it through /api/server/stop, and verify the process exits
with status 0 and removes the state file.

Environment:
  DEVPULSE_SERVER_JAR   Override the devpulse.jar path.
  DEVPULSE_SMOKE_PORT   Override the port (default: an ephemeral free port).
USAGE
}

while (($#)); do
	case "$1" in
		-h|--help) usage; exit 0 ;;
		*) echo "smoke-server: unknown argument: $1" >&2; usage >&2; exit 2 ;;
	esac
done

command -v curl >/dev/null 2>&1 || {
	echo "smoke-server: curl is required." >&2
	exit 1
}

if [[ ! -f "$JAR" ]]; then
	echo "smoke-server: building $JAR"
	mvn --batch-mode --no-transfer-progress --quiet \
		--file "$SCRIPT_DIR/pom.xml" \
		--projects :devpulse-cli --also-make package -DskipTests
fi

if [[ -z "$PORT" ]]; then
	if command -v python3 >/dev/null 2>&1; then
		PORT="$(python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1]); s.close()')"
	else
		PORT=18081
	fi
fi

work="$(mktemp -d)"
pid=""
cleanup() {
	if [[ -n "$pid" ]] && kill -0 "$pid" 2>/dev/null; then
		kill "$pid" 2>/dev/null || true
		wait "$pid" 2>/dev/null || true
	fi
	rm -rf "$work"
}
trap cleanup EXIT

mkdir -p "$work/home" "$work/workspace"
cat > "$work/server.conf" <<EOF
devpulse {
  server {
    host = "127.0.0.1"
    port = $PORT
    browser-auth = false
  }
  run {
    directory = "$work/workspace"
  }
  storage {
    database = "$work/home/.devpulse/server-data"
    runs = "$work/home/.devpulse/runs"
  }
}
EOF

echo "smoke-server: starting on 127.0.0.1:$PORT"
java -Duser.home="$work/home" -cp "$JAR" io.github.devpulse.server.ServerMain \
	-c "$work/server.conf" >"$work/server.log" 2>&1 &
pid=$!

health=""
for _ in $(seq 1 100); do
	if ! kill -0 "$pid" 2>/dev/null; then
		echo "smoke-server: server exited during startup" >&2
		sed -n '1,120p' "$work/server.log" >&2
		exit 1
	fi
	health="$(curl -fsS -H 'X-Devpulse-Client: smoke' \
		"http://127.0.0.1:$PORT/api/health" 2>/dev/null || true)"
	if [[ -n "$health" ]]; then
		break
	fi
	sleep 0.1
done

if [[ -z "$health" ]]; then
	echo "smoke-server: health check timed out" >&2
	sed -n '1,120p' "$work/server.log" >&2
	exit 1
fi

boot="$(printf '%s' "$health" | sed -n 's/.*"bootId"[[:space:]]*:[[:space:]]*"\([^"]*\)".*/\1/p')"
if [[ -z "$boot" ]]; then
	echo "smoke-server: health response has no bootId: $health" >&2
	exit 1
fi

curl -fsS -X POST \
	-H 'X-Devpulse-Client: smoke' \
	-H "X-Devpulse-Boot-Id: $boot" \
	"http://127.0.0.1:$PORT/api/server/stop" >/dev/null

for _ in $(seq 1 100); do
	if ! kill -0 "$pid" 2>/dev/null; then
		break
	fi
	sleep 0.1
done

if kill -0 "$pid" 2>/dev/null; then
	echo "smoke-server: server did not exit after stop" >&2
	exit 1
fi

set +e
wait "$pid"
status=$?
set -e
if [[ "$status" -ne 0 ]]; then
	echo "smoke-server: server exited with status $status" >&2
	sed -n '1,120p' "$work/server.log" >&2
	exit 1
fi

state="$work/home/.devpulse/server.json"
if [[ -e "$state" ]]; then
	echo "smoke-server: state file was not removed: $state" >&2
	exit 1
fi

echo "smoke-server: OK"
