#!/usr/bin/env python3
"""Require recent application events from each service in the Elasticsearch index."""
import argparse
import json
import time
from urllib.error import URLError
from urllib.request import Request, urlopen

SERVICES = {"payments-api", "ledger-service", "webhook-dispatcher", "risk-service"}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--elasticsearch", default="http://127.0.0.1:9200")
    parser.add_argument("--timeout", type=int, default=60)
    args = parser.parse_args()
    payload = {
        "size": 0,
        "query": {"range": {"@timestamp": {"gte": "now-10m"}}},
        "aggs": {"services": {"terms": {"field": "service"}}},
    }
    endpoint = args.elasticsearch.rstrip("/") + "/payflow-logs-*/_search"
    request = Request(endpoint, data=json.dumps(payload).encode(), headers={"Content-Type": "application/json"})
    end = time.monotonic() + args.timeout
    observed = set()
    while time.monotonic() < end:
        try:
            with urlopen(request, timeout=4) as response:
                buckets = json.load(response)["aggregations"]["services"]["buckets"]
            observed = {bucket["key"] for bucket in buckets}
            if SERVICES <= observed:
                print("Filebeat logs indexed for " + ", ".join(sorted(SERVICES)))
                return
        except (URLError, TimeoutError):
            pass
        time.sleep(1)
    raise SystemExit("Missing live service logs for " + ", ".join(sorted(SERVICES - observed)))


if __name__ == "__main__":
    main()
