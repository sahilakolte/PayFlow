#!/usr/bin/env python3
"""Send synthetic card patterns through Logstash, then check the document indexed by Elasticsearch."""
import argparse
import json
import re
import socket
import time
from urllib.error import URLError
from urllib.request import Request, urlopen
from uuid import uuid4

TEST_VALUES = ("4242424242424242", "5555-5555-5555-4444", "4000 0000 0000 0002", "1234567890123",
               "1234567890123456789")


def find_probe(url, request_id):
    query = json.dumps({"query": {"term": {"request_id": request_id}}}).encode()
    request = Request(f"{url}/payflow-logs-*/_search", data=query, headers={"Content-Type": "application/json"})
    with urlopen(request, timeout=4) as response:
        return json.load(response)["hits"]["hits"]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--elasticsearch", default="http://127.0.0.1:9200")
    parser.add_argument("--logstash-port", type=int, default=5050)
    parser.add_argument("--timeout", type=int, default=90)
    args = parser.parse_args()

    # Keep the unique probe ID alphabetic so a random digit run cannot be masked.
    probe = uuid4().hex.translate(str.maketrans("0123456789abcdef", "abcdefghijklmnop"))
    request_id = f"leak-guard-{probe}"
    event = {"service": "payments-api", "event": "log_guard_probe", "request_id": request_id,
             "message": "Synthetic test cards: " + ", ".join(TEST_VALUES)}
    envelope = json.dumps({"message": json.dumps(event)}).encode() + b"\n"
    with socket.create_connection(("127.0.0.1", args.logstash_port), timeout=5) as conn:
        conn.sendall(envelope)

    until = time.monotonic() + args.timeout
    while time.monotonic() < until:
        try:
            hits = find_probe(args.elasticsearch.rstrip("/"), request_id)
            if hits:
                source = hits[0]["_source"]
                serialized = json.dumps(source)
                for value in TEST_VALUES:
                    digits = re.sub(r"[ -]", "", value)
                    if value in serialized or digits in serialized:
                        raise SystemExit("Leak guard failed: Elasticsearch contains an unmasked test number")
                    if "**** **** **** " + digits[-4:] not in source["message"]:
                        raise SystemExit("Leak guard failed: expected masked value is missing")
                print("Leak guard passed: probe indexed and all five test numbers masked")
                return
        except (URLError, TimeoutError):
            pass
        time.sleep(1)
    raise SystemExit("Leak guard failed: probe never arrived in Elasticsearch")


if __name__ == "__main__":
    main()
