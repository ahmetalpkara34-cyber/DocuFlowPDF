"""Moving-average crossover strategy (pure logic, no network calls).

Rules (from the video prompt):
  - Compute the 20-day and 50-day simple moving averages of the daily close.
  - BUY 10 shares when the 20-day crosses ABOVE the 50-day and we don't hold the symbol.
  - SELL the whole position when the 20-day crosses BELOW the 50-day.
  - Otherwise HOLD and do nothing.
"""
from dataclasses import dataclass

FAST = 20
SLOW = 50


def sma(values, window):
    """Simple moving average of the last `window` values."""
    if len(values) < window:
        raise ValueError(f"need at least {window} values, got {len(values)}")
    return sum(values[-window:]) / window


@dataclass
class Signal:
    action: str            # "BUY", "SELL" or "HOLD"
    reason: str
    fast_today: float
    slow_today: float
    fast_yesterday: float
    slow_yesterday: float


def decide(closes, holding_qty, fast=FAST, slow=SLOW):
    """Return a Signal from a list of daily closes (oldest -> newest, last one = today)."""
    if len(closes) < slow + 1:
        raise ValueError(f"need at least {slow + 1} daily closes, got {len(closes)}")

    f_t, s_t = sma(closes, fast), sma(closes, slow)
    f_y, s_y = sma(closes[:-1], fast), sma(closes[:-1], slow)

    crossed_up = f_y <= s_y and f_t > s_t
    crossed_down = f_y >= s_y and f_t < s_t

    if crossed_up and holding_qty <= 0:
        action, reason = "BUY", f"{fast}-day crossed above {slow}-day and no position held"
    elif crossed_up:
        action, reason = "HOLD", f"{fast}-day crossed above {slow}-day but already holding {holding_qty}"
    elif crossed_down and holding_qty > 0:
        action, reason = "SELL", f"{fast}-day crossed below {slow}-day; closing {holding_qty} shares"
    elif crossed_down:
        action, reason = "HOLD", f"{fast}-day crossed below {slow}-day but nothing to sell"
    else:
        trend = "above" if f_t > s_t else "below"
        action, reason = "HOLD", f"no crossover ({fast}-day is {trend} {slow}-day)"

    return Signal(action, reason, f_t, s_t, f_y, s_y)
