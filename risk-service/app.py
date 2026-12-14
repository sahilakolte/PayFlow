import json
import os
import re
from datetime import UTC, datetime
from time import monotonic
from typing import Annotated, Literal
from uuid import uuid4

from fastapi import FastAPI, Request
from fastapi.exceptions import RequestValidationError
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

from scoring import MerchantVelocity, score_payment


Country = Annotated[str, Field(pattern=r"^[A-Za-z]{2}$")]
Identifier = Annotated[str, Field(pattern=r"^[A-Za-z0-9_.:-]{1,64}$")]
CARD_NUMBER = re.compile(r"(?:[0-9][ -]?){12}[0-9]")


class ScoreRequest(BaseModel):
    payment_intent: Identifier
    merchant_id: Identifier
    amount: Annotated[int, Field(strict=True, gt=0, le=99_999_999)]
    currency: Annotated[str, Field(pattern=r"^[A-Za-z]{3}$")]
    card_country: Country | None = None
    ip_country: Country | None = None
    merchant_country: Country | None = None


class ScoreResponse(BaseModel):
    verdict: Literal["allow", "review", "block"]
    score: Annotated[int, Field(ge=0, le=100)]
    reasons: list[str]


class ErrorDetail(BaseModel):
    type: str
    code: str
    message: str


class ErrorResponse(BaseModel):
    error: ErrorDetail


def log_identifier(value: str | None) -> str | None:
    if not value or not re.fullmatch(r"[A-Za-z0-9_.:-]{1,64}", value):
        return None
    if CARD_NUMBER.search(value) or value.startswith(("sk_", "whsec_")):
        return None
    return value


def create_app(velocity: MerchantVelocity | None = None) -> FastAPI:
    app = FastAPI(title="PayFlow Risk Service")
    velocity = velocity if velocity is not None else MerchantVelocity()
    default_merchant_country = os.getenv("RISK_MERCHANT_COUNTRY") or None
    if default_merchant_country and not re.fullmatch(r"[A-Za-z]{2}", default_merchant_country):
        raise ValueError("RISK_MERCHANT_COUNTRY must be a two-letter country code")
    version = os.getenv("APP_VERSION", "dev")

    @app.middleware("http")
    async def log_request(request: Request, call_next):
        start = monotonic()
        request_id = log_identifier(request.headers.get("X-Request-Id")) or f"req_{uuid4().hex}"
        status = 500
        try:
            response = await call_next(request)
            status = response.status_code
            response.headers["Request-Id"] = request_id
            return response
        finally:
            verdict = getattr(request.state, "risk_verdict", None)
            entry = {
                "timestamp": datetime.now(UTC).isoformat(),
                "level": "ERROR" if status >= 500 else "INFO",
                "service": "risk-service",
                "request_id": request_id,
                "merchant_id": getattr(request.state, "merchant_id", None),
                "idempotency_key": log_identifier(request.headers.get("Idempotency-Key")),
                "event": getattr(request.state, "event", "http_request"),
                "status": status,
                "latency_ms": round((monotonic() - start) * 1000),
                "decline_reason": "fraud_suspected" if verdict == "block" else None,
                "risk_verdict": verdict,
                "version": version,
            }
            print(json.dumps(entry), flush=True)

    @app.exception_handler(RequestValidationError)
    async def invalid_request(_request: Request, exc: RequestValidationError):
        invalid_json = any(error["type"] == "json_invalid" for error in exc.errors())
        error = ErrorDetail(
            type="invalid_request_error",
            code="invalid_json" if invalid_json else "parameter_invalid",
            message="Could not parse request body" if invalid_json else "Invalid score request",
        )
        return JSONResponse(status_code=422, content=ErrorResponse(error=error).model_dump())

    @app.get("/health")
    async def health() -> dict[str, str]:
        return {"status": "ok"}

    @app.post("/v1/score", responses={422: {"model": ErrorResponse}})
    async def score(body: ScoreRequest, request: Request) -> ScoreResponse:
        attempts = velocity.record(body.merchant_id, body.payment_intent)
        reference_country = body.ip_country or body.merchant_country or default_merchant_country
        points, reasons = score_payment(body.amount, attempts, body.card_country, reference_country)
        result = ScoreResponse(
            verdict="block" if points >= 100 else "review" if points >= 50 else "allow",
            score=points,
            reasons=reasons,
        )
        request.state.event = "risk_scored"
        request.state.merchant_id = log_identifier(body.merchant_id)
        request.state.risk_verdict = result.verdict
        return result

    return app


app = create_app()
