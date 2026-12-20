import os, sys
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import pytest
from strategy import decide, sma


def test_sma():
    assert sma([1, 2, 3, 4], 2) == 3.5


def bullish_cross():
    # long decline then a sharp rally: the 20-day crosses above the 50-day on the last day
    closes = [100 - i * 0.5 for i in range(60)]
    while True:
        closes.append(closes[-1] + 3)
        s = decide(closes, 0)
        if s.fast_today > s.slow_today:
            return closes


def bearish_cross():
    closes = [50 + i * 0.5 for i in range(60)]
    while True:
        closes.append(closes[-1] - 3)
        s = decide(closes, 10)
        if s.fast_today < s.slow_today:
            return closes


def test_buy_on_bullish_cross_when_flat():
    assert decide(bullish_cross(), 0).action == "BUY"


def test_no_double_buy():
    assert decide(bullish_cross(), 10).action == "HOLD"


def test_sell_on_bearish_cross():
    assert decide(bearish_cross(), 10).action == "SELL"


def test_no_sell_when_flat():
    assert decide(bearish_cross(), 0).action == "HOLD"


def test_hold_without_cross():
    assert decide([float(i) for i in range(1, 80)], 0).action == "HOLD"


def test_needs_enough_data():
    with pytest.raises(ValueError):
        decide([1.0] * 50, 0)


def test_backtest_runs():
    from backtest import backtest
    closes = bullish_cross() + bearish_cross()[60:]
    trades, pnl, held = backtest(list(range(len(closes))), closes)
    assert [t[1] for t in trades][:1] == ["BUY"]
