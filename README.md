# PayFlow

PayFlow is a simulated payment processor and DevSecOps demo. It handles payment intents, captures, refunds, double-entry ledger reconciliation, fraud screening, and signed webhook delivery. The merchant dashboard reads the API, while Filebeat, Logstash, Elasticsearch, and Kibana show what happened across the services.

[Architecture and delivery path](docs/architecture.md) · [Dashboard and risk API contract](api/openapi.yaml) · [Risk-service rules and tests](risk-service/README.md)

## Run locally

Use Docker with Compose v2. For the observability stack, allow about 4 GiB of Docker memory for Elastic components on top of the application. Compose binds the dashboard, Kibana, Elasticsearch, and the synthetic log input to localhost. The observability stack uses demo settings with Elastic authentication disabled.

```sh
RISK_ENABLED=true docker compose -f docker-compose.yml -f compose.observability.yml up --build -d --wait
DASHBOARD_URL=http://127.0.0.1:3000 EXPECT_RISK=true python3 scripts/e2e_test.py
sh observability/import-dashboards.sh
python3 tests/observability/check_live_logs.py
python3 tests/observability/test_leak_guard.py
```

Open [the merchant dashboard](http://127.0.0.1:3000) and connect with the local demo merchant key `sk_test_demo_key`, or with your `MERCHANT_API_KEY` if you set one. The end-to-end test seeds successful and declined payments, a refund, an idempotent replay, and webhook deliveries. In [Kibana](http://127.0.0.1:5601), open **Discover** and choose **PayFlow logs**, or open **Dashboards** and choose one of the six PayFlow views. Use the last 15 minutes while generating traffic. The charts show payment outcomes, p95 API latency, decline reasons, fraud verdicts, webhook failures and retries, and idempotent replays.

The main Compose file also runs on its own for application development. Set `DOCKER_CONTAINERS_DIR` if Docker stores JSON container logs outside `/var/lib/docker/containers`. Filebeat only forwards the four application services' JSON messages from the current Compose project.

## Dashboard against an OpenAPI mock

With Node 22 and npm, run Prism from the repo root in one terminal and Vite in another. Enter any demo bearer value, such as `mock-key`, in the dashboard. Set `VITE_API_BASE_URL` to point the same frontend at a different API. The default Docker image uses its same-origin nginx proxy.

```sh
npx --yes @stoplight/prism-cli@5 mock -h 127.0.0.1 -p 4010 api/openapi.yaml
```

```sh
cd merchant-dashboard
npm ci
npm test
npm run build
VITE_API_BASE_URL=http://127.0.0.1:4010 npm run dev
```

## Delivery pipeline

| Jenkins stage | What it checks or deploys |
|---|---|
| Checkout and unit tests | Reads the Git SHA. Runs Maven, risk-service pytest with JUnit and Cobertura output, and the dashboard component tests. |
| Build and integration | Builds all five images. Starts Compose, exercises payments, ledger, risk, webhooks, and dashboard routes, checks real service logs and the leak guard, and imports the Kibana saved objects. |
| Publish | Reads the Docker Hub token from Vault, then pushes the Git SHA and `latest` tags. |
| Deploy and exercise | Ansible applies the SHA-tagged Kubernetes workloads, refreshes Elastic resources and the saved objects, and waits for rolling deployments. The separate k6 idempotency test runs during the update. |
| Ledger gate | Reconciles payments and refunds against ledger postings and rolls back if the check fails. |

| Grading area | Evidence |
|---|---|
| Working project | Dashboard refresh shows a new Git SHA and build time. Discover shows live service logs. |
| Domain-specific | Double-entry accounting, fraud verdicts, and signed webhook delivery. |
| Innovation | Ledger reconciliation gate, zero-double-charge check, and card-number leak guard. |
| Advanced features | Rolling updates and CPU-based Payments API autoscaling. |

Ansible's [provisioning playbook](ansible/site.yml) prepares Minikube, ingress, metrics-server, Vault, and ELK. Configure the [inventory](ansible/inventories/) and [example secrets](ansible/secrets.example.yml) for the demo host. The Kubernetes dashboard is reached at `payflow.local` through ingress. Use `kubectl -n payflow port-forward svc/kibana 5601:5601` to open the cluster's Kibana in a browser.

## Ten-minute demo

1. **Application and graded refresh.** Open the dashboard, select a payment, and show its capture/refund ledger and webhook attempts. Push a visible dashboard change. Watch the rolling deploy, then refresh to see the change and the API's new Git SHA and build time. Refresh while the rollout is in progress to show that the application stays reachable.
2. **Live logs.** Generate a few payments and replay an idempotency key with the same payload. Open Discover and filter by `service`, `request_id`, or `event`. To populate the webhook failure dashboard, enable the demo receiver failure flag, generate a payment, and reset the flag after a retry appears.
   ```sh
   curl -fsS -X POST 'http://localhost:9082/mock-merchant/mode?fail=true'
   # Generate a test payment from the API or rerun the end-to-end script after the demo.
   curl -fsS -X POST 'http://localhost:9082/mock-merchant/mode?fail=false'
   ```
3. **HPA.** Watch `kubectl -n payflow get hpa payments-api -w` and `kubectl -n payflow get pods -l app=payments-api -w`. Against your Minikube ingress, run the load script with the demo merchant key. Watch CPU rise above the configured 60% target and the replica count increase from two. After load stops, the scale-down stabilization window is two minutes. The script creates unconfirmed demo intents with unique idempotency keys so the load does not capture funds.
   ```sh
   BASE_URL="http://$(minikube ip)" HOST_HEADER=payflow.local \
     API_KEY="$DEMO_MERCHANT_API_KEY" k6 run tests/k6/hpa-load.js
   ```
   The default target is 80 requests per second for a one-minute peak. The autoscaler can add two pods per three minutes to stagger JVM startup on the shared demo node. Use `PEAK_RATE` and `HOLD` to tune the run for the demo machine, keeping the configured request budget in mind.
4. **Fraud and safety checks.** Show an `allow`, `review`, or `block` in the fraud dashboards. Show the CI leak-guard result, the idempotency check and the ledger reconciliation output. These demonstrate fraud screening and the three PayFlow innovations alongside rolling delivery.

The Kibana bundle can be recovered by rerunning `sh observability/import-dashboards.sh`. To regenerate the source definitions after editing a metric, run `python3 observability/make_saved_objects.py`, import into the pinned Kibana version, and export the six dashboards with their references plus **PayFlow logs**. Test
