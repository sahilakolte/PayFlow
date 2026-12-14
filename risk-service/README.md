# PayFlow risk service

The Payments API calls `POST /v1/score` before capturing a payment. The service returns `verdict`, `score`, and `reasons`. Payments API rejects `block` and currently continues processing `allow` and `review`.

From the root of the repo, start Compose with screening enabled:

```sh
RISK_ENABLED=true docker compose up --build -d --wait
```

The service listens on port 5000 within the Compose network. Its health probe is `GET /health`, and `GET /openapi.json` describes its API. To call it directly during development, install `requirements.txt` in a virtual environment and run `python -m uvicorn app:app --port 5000 --no-access-log` from this directory.

```sh
curl -s http://127.0.0.1:5000/v1/score \
  -H 'Content-Type: application/json' \
  -d '{"payment_intent":"pi_demo","merchant_id":"mer_demo","amount":100000,"currency":"inr"}'
```

```json
{"verdict":"review","score":50,"reasons":["amount_review"]}
```

| Rule | Review points | Block points |
| --- | --- | --- |
| Merchant velocity | 50 from the fifth distinct intent in a rolling 60-second window | 100 from the tenth |
| Amount | 50 from 100,000 minor units | 100 from 500,000 minor units |
| Country | 50 when the card country differs from the IP country or merchant country | Adds to other rules |

Scores add up to a maximum of 100. A score of 0 allows, 50 flags for review, and 100 blocks. The amount thresholds are demo thresholds in minor units with no currency conversion. Velocity state is in memory, so use a single service process for a shared window across its callers. The window resets on restart.

The country rule checks `ip_country` first, followed by `merchant_country` and the configured `RISK_MERCHANT_COUNTRY`. Compose sets the demo merchant country to `IN` by default. The Java client sends a raw IP address, and the service does not perform IP geolocation. If either country is unknown, the rule contributes zero points. The JSON request log uses the shared log fields and excludes request bodies, card data, and authorization headers.

## Tests and CI reports

Run from this directory in a Python virtual environment:

```sh
python -m pip install -r requirements-test.txt
python -m pytest --junitxml=reports/junit.xml --cov=app --cov=scoring --cov-report=term-missing --cov-report=xml:reports/cobertura.xml
```
