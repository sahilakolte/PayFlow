#!/usr/bin/env python3
"""
Money correctness gate, run by jenkins after every deploy.

Passes only if:
  - ledger total debits == total credits and every transaction balances
  - every captured payment / refund has exactly one matching ledger transaction
  - no idempotency key created two payments
Exit code 1 means the release is bad and should be rolled back.
"""
import argparse
import json
import sys
import time
import urllib.error
import urllib.request


def get(url):
    try:
        with urllib.request.urlopen(url, timeout=10) as r:
            return r.status, json.loads(r.read())
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read() or b"{}")


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--payments-url", default="http://localhost:9080")
    p.add_argument("--ledger-url", default="http://localhost:9081")
    p.add_argument("--timeout", type=int, default=120, help="seconds to wait for the outbox to drain")
    args = p.parse_args()

    # wait until payments-api has pushed everything to the ledger
    deadline = time.time() + args.timeout
    while True:
        try:
            _, rec = get(args.payments_url + "/internal/reconcile")
        except Exception as e:  # service still starting
            rec = None
            print("reconcile not reachable yet:", e)
        if rec is not None and rec.get("pending_ledger_postings", 1) == 0:
            break
        if time.time() > deadline:
            print("GATE FAILED: ledger postings still pending after", args.timeout, "s")
            print(json.dumps(rec, indent=2))
            return 1
        if rec is not None:
            print("waiting, pending ledger postings:", rec.get("pending_ledger_postings"))
        time.sleep(3)

    status, integrity = get(args.ledger_url + "/v1/integrity")
    print("ledger integrity:", json.dumps(integrity, indent=2))
    print("reconcile:", json.dumps(rec, indent=2))

    failed = []
    if status != 200 or not integrity.get("balanced"):
        failed.append("ledger is not balanced")
    if rec.get("missing"):
        failed.append("%d payments/refunds have no ledger entry" % len(rec["missing"]))
    if rec.get("mismatched"):
        failed.append("%d ledger amounts do not match payments" % len(rec["mismatched"]))
    if rec.get("unknown"):
        failed.append("%d ledger transactions with no payment" % len(rec["unknown"]))
    if rec.get("duplicate_idempotency_keys", 0) > 0:
        failed.append("idempotency key used for more than one payment (double charge)")

    if failed:
        print("GATE FAILED:")
        for f in failed:
            print("  -", f)
        return 1
    print("GATE PASSED: %s payments, %s refunds, debits = credits = %s" % (
        rec.get("payments_checked"), rec.get("refunds_checked"), integrity.get("total_debits")))
    return 0


if __name__ == "__main__":
    sys.exit(main())
