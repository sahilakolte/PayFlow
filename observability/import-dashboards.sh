#!/usr/bin/env sh
set -eu
path=$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd)
curl --silent --show-error --fail-with-body \
    -H 'kbn-xsrf: payflow' \
    -F "file=@$path/payflow-dashboards.ndjson" \
    "${KIBANA_URL:-http://127.0.0.1:5601}/api/saved_objects/_import?overwrite=true" |
    python3 -c 'import json, sys; result = json.load(sys.stdin); print(json.dumps(result, indent=2)); sys.exit(not result.get("success", False))'
