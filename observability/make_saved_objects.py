#!/usr/bin/env python3
"""Regenerate the PayFlow data view, visualization library, and six dashboards."""
import json
from pathlib import Path


def terms(field):
    return {"terms": {"field": field, "size": 10}}


def timeline(**metrics):
    return {
        "date_histogram": {"field": "@timestamp", "fixed_interval": "1m", "min_doc_count": 0},
        "aggs": metrics,
    }


def visualization(title, filters, buckets, encoding, mark, transforms=()):
    spec = {
        "$schema": "https://vega.github.io/schema/vega-lite/v5.json",
        "data": {
            "url": {
                "index": "payflow-logs-*",
                "body": {
                    "size": 0,
                    "query": {"bool": {
                        "must": ["%dashboard_context-must_clause%"],
                        "must_not": ["%dashboard_context-must_not_clause%"],
                        "filter": ["%dashboard_context-filter_clause%",
                                   {"range": {"@timestamp": {"%timefilter%": True}}}, *filters],
                    }},
                    "aggs": {"chart": buckets},
                },
            },
            "format": {"property": "aggregations.chart.buckets"},
        },
        "height": "container",
        "width": "container",
        "mark": mark,
        "encoding": encoding,
        "transform": list(transforms),
    }
    state = {"title": title, "type": "vega", "params": {"spec": json.dumps(spec)}, "aggs": []}
    return {"title": title, "visState": json.dumps(state), "description": "",
            "uiStateJSON": "{}", "version": 1,
            "kibanaSavedObjectMeta": {"searchSourceJSON": "{}"}}


def category(title, label, value="doc_count", value_label="Count", fmt="d"):
    return {"x": {"field": "key", "type": "nominal", "title": label, "sort": "-y"},
            "y": {"field": value, "type": "quantitative", "title": title, "axis": {"format": fmt}},
            "color": {"field": "key", "type": "nominal", "legend": None},
            "tooltip": [{"field": "key", "title": label},
                        {"field": value, "type": "quantitative", "title": value_label, "format": fmt}]}


def temporal(field, title):
    return {"x": {"field": "key", "type": "temporal", "title": "Time"},
            "y": {"field": field, "type": "quantitative", "title": title},
            "tooltip": [{"field": "key", "type": "temporal", "title": "Time"},
                        {"field": field, "type": "quantitative", "title": title}]}


def term(field, value):
    return {"term": {field: value}}


def main():
    charts = [
        ("payment-outcomes", "Payment success vs decline rate",
         [term("event", "payment_result")], terms("outcome"),
         category("Share of payment results", "Result", "rate", "Rate", ".1%"), "bar",
         [{"joinaggregate": [{"op": "sum", "field": "doc_count", "as": "total"}]},
          {"calculate": "datum.doc_count / datum.total", "as": "rate"}]),
        ("api-latency", "p95 API latency",
         [term("service", "payments-api"), term("event", "http_request"), {"prefix": {"path": "/v1/"}}],
         timeline(p95={"percentiles": {"field": "latency_ms", "percents": [95], "keyed": False}}),
         temporal("p95_ms", "p95 latency (ms)"), {"type": "line", "point": True},
         [{"calculate": "datum.p95.values[0] && datum.p95.values[0].value", "as": "p95_ms"}]),
        ("decline-reasons", "Declines by reason",
         [term("event", "payment_result"), term("outcome", "declined")], terms("decline_reason"),
         category("Declines", "Reason"), "bar", []),
        ("fraud-verdicts", "Fraud verdicts",
         [term("service", "risk-service"), term("event", "risk_scored")], terms("risk_verdict"),
         category("Payments scored", "Verdict"), "bar", []),
        ("webhook-failures", "Webhook delivery failures and retries",
         [term("event", "webhook_delivery"), {"terms": {"outcome": ["retry", "dead_lettered"]}}], terms("outcome"),
         category("Delivery attempts", "Outcome"), "bar", []),
        ("idempotent-replays", "Requests replayed via idempotency keys",
         [term("service", "payments-api"), term("event", "http_request"), term("replayed", True)], timeline(),
         temporal("doc_count", "Replayed requests"), {"type": "line", "point": True}, []),
    ]
    objects = [{
        "type": "index-pattern", "id": "payflow-logs",
        "attributes": {"title": "payflow-logs-*", "name": "PayFlow logs", "timeFieldName": "@timestamp"},
        "references": [],
    }]
    for slug, title, *chart in charts:
        identifier = f"payflow-{slug}"
        objects.append({"id": identifier, "type": "visualization",
                        "attributes": visualization(title, *chart), "references": []})
        panel = {"version": "8.19.4", "type": "visualization", "panelIndex": "1", "panelRefName": "panel_1",
                 "gridData": {"x": 0, "y": 0, "w": 48, "h": 18, "i": "1"}, "embeddableConfig": {}}
        objects.append({
            "id": identifier, "type": "dashboard",
            "attributes": {"title": title, "description": "", "panelsJSON": json.dumps([panel]),
                           "timeRestore": False, "optionsJSON": '{"useMargins":true,"hidePanelTitles":true}',
                           "kibanaSavedObjectMeta": {"searchSourceJSON": '{"query":{"language":"kuery","query":""},"filter":[]}'}},
            "references": [{"type": "visualization", "id": identifier, "name": "panel_1"}],
        })
    path = Path(__file__).with_name("payflow-dashboards.ndjson")
    path.write_text("".join(json.dumps(item, separators=(",", ":")) + "\n" for item in objects), encoding="utf-8")


if __name__ == "__main__":
    main()
