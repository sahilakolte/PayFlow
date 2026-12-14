#!/usr/bin/env sh
set -eu
path=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd)
log=$(mktemp)
kubectl -n "${PAYFLOW_NAMESPACE:-payflow}" port-forward --address 127.0.0.1 svc/kibana :5601 >"$log" 2>&1 &
forward=$!
trap 'kill "$forward" 2>/dev/null || true; rm -f "$log"' EXIT
for attempt in $(seq 1 20); do
    port=$(awk '/Forwarding from 127\.0\.0\.1:/ {split($3, addr, ":"); print addr[2]; exit}' "$log")
    if [ -n "$port" ]; then
        KIBANA_URL="http://127.0.0.1:$port" sh "$path/import-dashboards.sh"
        exit "$?"
    fi
    sleep 1
done
cat "$log" >&2
exit 1
