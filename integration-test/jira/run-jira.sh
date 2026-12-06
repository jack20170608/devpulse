#!/bin/bash

set -euo pipefail

unset JAVA_TOOL_OPTIONS

if ! command -v jira >/dev/null 2>&1; then
	echo "Jira CLI moved to https://github.com/jack20170608/jira-cli; install it before running this helper." >&2
	exit 1
fi

exec jira "$@"
