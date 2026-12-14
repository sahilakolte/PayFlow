import json

import pytest
from fastapi.testclient import TestClient

from app import create_app
from scoring import MerchantVelocity


PAYMENT = {
    "payment_intent": "pi_demo",
    "merchant_id": "mer_demo",
    "amount": 49900,
    "currency": "inr",
    "email": "demo@example.test",
    "card_last4": "4242",
    "card_country": None,
    "ip": "192.0.2.1",
}


@pytest.fixture
def client(monkeypatch):
    monkeypatch.delenv("RISK_MERCHANT_COUNTRY", raising=False)
    with TestClient(create_app()) as client:
        yield client


def score(client, **fields):
    response = client.post("/v1/score", json=PAYMENT | fields)
    assert response.status_code == 200, response.text
    return response.json()


@pytest.mark.parametrize(
    "amount, verdict, points, reasons",
    [
        (99_999, "allow", 0, []),
        (100_000, "review", 50, ["amount_review"]),
        (499_999, "review", 50, ["amount_review"]),
        (500_000, "block", 100, ["amount_block"]),
    ],
)
def test_amount_thresholds(client, amount, verdict, points, reasons):
    assert score(client, amount=amount) == {"verdict": verdict, "score": points, "reasons": reasons}


@pytest.mark.parametrize(
    "fields, verdict, reasons",
    [
        ({"card_country": "us", "ip_country": "US", "merchant_country": "IN"}, "allow", []),
        ({"card_country": "US", "merchant_country": "IN"}, "review", ["country_mismatch"]),
        ({"card_country": "US", "ip_country": "IN", "amount": 100_000}, "block",
         ["amount_review", "country_mismatch"]),
        ({"card_country": "US"}, "allow", []),
        ({"merchant_country": "IN"}, "allow", []),
    ],
)
def test_country_comparison(client, fields, verdict, reasons):
    result = score(client, **fields)
    assert result["verdict"] == verdict
    assert result["reasons"] == reasons


def test_merchant_country_fallback(monkeypatch):
    monkeypatch.setenv("RISK_MERCHANT_COUNTRY", "IN")
    with TestClient(create_app()) as client:
        assert score(client, card_country="US")["reasons"] == ["country_mismatch"]
        assert score(client, card_country="US", merchant_country="US")["verdict"] == "allow"


def test_invalid_merchant_country_config(monkeypatch):
    monkeypatch.setenv("RISK_MERCHANT_COUNTRY", "India")
    with pytest.raises(ValueError, match="two-letter country code"):
        create_app()


def test_merchant_velocity_and_exact_window_boundary(monkeypatch):
    monkeypatch.delenv("RISK_MERCHANT_COUNTRY", raising=False)
    now = 0
    with TestClient(create_app(MerchantVelocity(clock=lambda: now))) as client:
        for index in range(1, 11):
            result = score(client, payment_intent=f"pi_{index}")
            expected = (
                {"verdict": "allow", "score": 0, "reasons": []} if index < 5 else
                {"verdict": "review", "score": 50, "reasons": ["velocity_review"]} if index < 10 else
                {"verdict": "block", "score": 100, "reasons": ["velocity_block"]}
            )
            assert result == expected
        assert score(client, merchant_id="mer_other")["verdict"] == "allow"
        now = 59.999
        assert score(client, payment_intent="pi_1")["verdict"] == "block"
        now = 60
        assert score(client, payment_intent="pi_1")["verdict"] == "allow"


def test_retries_do_not_raise_velocity(client):
    for _ in range(12):
        assert score(client)["verdict"] == "allow"


def test_total_score_is_capped(client):
    result = score(client, amount=500_000, card_country="GB", merchant_country="IN")
    assert result == {"verdict": "block", "score": 100, "reasons": ["amount_block", "country_mismatch"]}


def test_request_log_does_not_include_sensitive_inputs(client, capsys):
    test_card = "4242424242424242"
    response = client.post(
        "/v1/score",
        json=PAYMENT | {"amount": 500_000, "card_number": test_card, "cvv": "321"},
        headers={"Authorization": "Bearer sk_test_secret", "X-Request-Id": "req_demo",
                 "Idempotency-Key": f"key-{test_card}"},
    )
    assert response.headers["Request-Id"] == "req_demo"
    output = capsys.readouterr().out
    assert test_card not in output
    assert "sk_test_secret" not in output
    assert PAYMENT["email"] not in output
    entry = json.loads(output)
    assert set(entry) == {"timestamp", "level", "service", "request_id", "merchant_id",
                          "idempotency_key", "event", "status", "latency_ms", "decline_reason",
                          "risk_verdict", "version"}
    assert entry["risk_verdict"] == "block"
    assert entry["merchant_id"] == "mer_demo"
    assert entry["decline_reason"] == "fraud_suspected"
    assert entry["idempotency_key"] is None


def test_invalid_input_is_not_reflected(client, capsys):
    test_card = "4242-4242-4242-4242"
    response = client.post("/v1/score", json=PAYMENT | {"card_country": test_card})
    assert response.status_code == 422
    assert response.json()["error"]["code"] == "parameter_invalid"
    assert test_card not in response.text
    assert test_card not in capsys.readouterr().out


def test_malformed_json_returns_an_error(client):
    response = client.post("/v1/score", content="{", headers={"Content-Type": "application/json"})
    assert response.status_code == 422
    assert response.json()["error"]["code"] == "invalid_json"


def test_health_and_openapi(client):
    assert client.get("/health").json() == {"status": "ok"}
    responses = client.get("/openapi.json").json()["paths"]["/v1/score"]["post"]["responses"]
    assert responses["200"]["content"]["application/json"]["schema"]["$ref"].endswith("/ScoreResponse")
