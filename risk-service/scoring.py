from collections import defaultdict, deque
from threading import Lock
from time import monotonic


class MerchantVelocity:
    """Count distinct payment intents per merchant over a rolling minute."""

    def __init__(self, clock=monotonic):
        self._clock = clock
        self._lock = Lock()
        self._attempts: deque[tuple[float, str, str]] = deque()
        self._payments: dict[str, set[str]] = defaultdict(set)

    def record(self, merchant: str, payment: str) -> int:
        with self._lock:
            now = self._clock()
            while self._attempts and self._attempts[0][0] <= now - 60:
                _, expired_merchant, expired_payment = self._attempts.popleft()
                payments = self._payments[expired_merchant]
                payments.remove(expired_payment)
                if not payments:
                    del self._payments[expired_merchant]

            payments = self._payments[merchant]
            if payment not in payments:
                self._attempts.append((now, merchant, payment))
                payments.add(payment)
            return len(payments)


def score_payment(
    amount: int, attempts: int, card_country: str | None, reference_country: str | None
) -> tuple[int, list[str]]:
    score = 0
    reasons = []

    if attempts >= 10:
        score += 100
        reasons.append("velocity_block")
    elif attempts >= 5:
        score += 50
        reasons.append("velocity_review")

    if amount >= 500_000:
        score += 100
        reasons.append("amount_block")
    elif amount >= 100_000:
        score += 50
        reasons.append("amount_review")

    if card_country and reference_country and card_country.upper() != reference_country.upper():
        score += 50
        reasons.append("country_mismatch")

    return min(score, 100), reasons
