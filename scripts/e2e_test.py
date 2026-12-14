#!/usr/bin/env python3
"""
End to end test against a running stack (docker compose or k8s).
Makes payments, retries them, refunds, and checks ledger + webhooks.
"""
import json
import os
import sys
import time
import urllib.error
import urllib.request
import uuid

PAYMENTS = os.environ.get("PAYMENTS_URL", "http://localhost:9080")
LEDGER = os.environ.get("LEDGER_URL", "http://localhost:9081")
WEBHOOKS = os.environ.get("WEBHOOKS_URL", "http://localhost:9082")
DASHBOARD = os.environ.get("DASHBOARD_URL")
EXPECT_RISK = os.environ.get("EXPECT_RISK") == "true"
API_KEY = os.environ.get("MERCHANT_API_KEY", "sk_test_demo_key")

failures = []


def call(method, url, body=None, key=None, auth=True):
    headers = {"Content-Type": "application/json"}
    if auth:
        headers["Authorization"] = "Bearer " + API_KEY
    if key:
        headers["Idempotency-Key"] = key
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(url, data=data, method=method, headers=headers)
    try:
        with urllib.request.urlopen(req, timeout=15) as r:
            return r.status, json.loads(r.read() or b"{}"), dict(r.headers)
    except urllib.error.HTTPError as e:
        return e.code, json.loads(e.read() or b"{}"), dict(e.headers)


def check(name, cond, extra=""):
    print(("PASS " if cond else "FAIL ") + name + (" " + str(extra) if extra and not cond else ""))
    if not cond:
        failures.append(name)


def wait_up():
    for url in (PAYMENTS, LEDGER, WEBHOOKS):
        for _ in range(60):
            try:
                with urllib.request.urlopen(url + "/actuator/health/readiness", timeout=3) as r:
                    if r.status == 200:
                        break
            except Exception:
                pass
            time.sleep(2)
        else:
            print("service not ready:", url)
            sys.exit(1)


def card(number="4242424242424242"):
    return {"number": number, "exp_month": 12, "exp_year": 2030, "cvc": "123", "country": "IN"}


def main():
    wait_up()

    s, _, _ = call("GET", PAYMENTS + "/v1/payment_intents", auth=False)
    check("no api key gives 401", s == 401)

    key = "e2e-" + uuid.uuid4().hex
    body = {"amount": 49900, "currency": "inr", "description": "e2e order", "customer_email": "e2e@test.com",
            "card": card(), "confirm": True}
    s, p1, _ = call("POST", PAYMENTS + "/v1/payment_intents", body, key)
    check("payment succeeds", s == 200 and p1.get("status") == "succeeded", (s, p1))
    check("card number not returned", "4242424242424242" not in json.dumps(p1))
    if EXPECT_RISK:
        check("risk service scores a normal payment", p1.get("risk_verdict") == "allow" and p1.get("risk_score") == 0)


    s, p2, h = call("POST", PAYMENTS + "/v1/payment_intents", body, key)
    check("retry with same key returns same payment", s == 200 and p2.get("id") == p1.get("id"), (s, p2))
    check("retry is marked as replayed", h.get("Idempotent-Replayed") == "true", h)

    body2 = dict(body, amount=100)
    s, err, _ = call("POST", PAYMENTS + "/v1/payment_intents", body2, key)
    check("same key with different body is rejected", s == 422, (s, err))

    s, d, _ = call("POST", PAYMENTS + "/v1/payment_intents",
                   dict(body, card=card("4000000000000002")), "e2e-" + uuid.uuid4().hex)
    check("decline card fails", s == 200 and d.get("status") == "failed"
          and d.get("decline_code") == "generic_decline", (s, d))

    # manual capture then partial refund
    s, m, _ = call("POST", PAYMENTS + "/v1/payment_intents",
                   dict(body, capture_method="manual", amount=20000), "e2e-" + uuid.uuid4().hex)
    check("manual payment waits for capture", m.get("status") == "requires_capture", (s, m))
    s, m, _ = call("POST", PAYMENTS + "/v1/payment_intents/%s/capture" % m.get("id"), {"amount_to_capture": 15000},
                   "e2e-" + uuid.uuid4().hex)
    check("capture works", s == 200 and m.get("amount_captured") == 15000, (s, m))

    s, r, _ = call("POST", PAYMENTS + "/v1/refunds", {"payment_intent": m.get("id"), "amount": 5000},
                   "e2e-" + uuid.uuid4().hex)
    check("partial refund works", s == 200 and r.get("amount") == 5000, (s, r))
    s, r2, _ = call("POST", PAYMENTS + "/v1/refunds", {"payment_intent": m.get("id"), "amount": 50000},
                    "e2e-" + uuid.uuid4().hex)
    check("over refund is rejected", s == 400, (s, r2))

    # let the outbox flush to ledger and rabbit
    time.sleep(3)
    s, tx, _ = call("GET", LEDGER + "/v1/transactions/" + str(p1.get("id")) + ":capture", auth=False)
    check("capture is in the ledger", s == 200 and len(tx.get("entries", [])) == 3, (s, tx))

    s, bal, _ = call("GET", PAYMENTS + "/v1/balance")
    check("balance endpoint works", s == 200 and bal.get("object") == "balance", (s, bal))

    s, integ, _ = call("GET", LEDGER + "/v1/integrity", auth=False)
    check("ledger is balanced", s == 200 and integ.get("balanced"), integ)

    s, rec, _ = call("GET", PAYMENTS + "/internal/reconcile", auth=False)
    check("payments reconcile with ledger", rec.get("ok"), rec)

    delivered = False
    for _ in range(15):
        s, att, _ = call("GET", WEBHOOKS + "/v1/webhook_attempts?merchant_id=mer_demo&limit=200", auth=False)
        if any(a.get("success") and a.get("event_type") == "payment_intent.succeeded" for a in att.get("data", [])):
            delivered = True
            break
        time.sleep(2)
    check("signed webhook was delivered", delivered)

    if DASHBOARD:
        s, version, _ = call("GET", DASHBOARD + "/version", auth=False)
        check("dashboard proxies build version and time", s == 200 and version.get("version") and version.get("build_time"))
        s, _, _ = call("GET", DASHBOARD + "/v1/webhook_attempts", auth=False)
        check("dashboard requires merchant authentication", s == 401)
        s, payments, _ = call("GET", DASHBOARD + "/v1/payment_intents")
        check("dashboard lists merchant payment and idempotency key", s == 200 and any(
            item["id"] == p1["id"] and item.get("idempotency_key") == key for item in payments.get("data", [])))
        s, transactions, _ = call("GET", DASHBOARD + "/v1/payment_intents/" + m["id"] + "/ledger")
        types = {transaction["type"] for transaction in transactions.get("data", [])}
        check("dashboard exposes capture and refund ledger entries", s == 200 and types == {"capture", "refund"})
        s, summary, _ = call("GET", DASHBOARD + "/v1/balance")
        check("dashboard loads merchant balance", s == 200 and bool(summary.get("available")))
        s, attempts, _ = call("GET", DASHBOARD + "/v1/webhook_attempts")
        check("dashboard loads merchant webhook attempts", s == 200 and any(
            item.get("merchant_id") == "mer_demo" and "dead_lettered" in item for item in attempts.get("data", [])))


    print()
    if failures:
        print("%d checks failed" % len(failures))
        sys.exit(1)
    print("all e2e checks passed")


if __name__ == "__main__":
    main()
