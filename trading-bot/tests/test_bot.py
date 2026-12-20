"""Drive bot.run_once with fake Alpaca clients (no network, no keys)."""
import os, sys
from datetime import datetime, timezone
from types import SimpleNamespace as NS
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
import bot
from tests.test_strategy import bullish_cross, bearish_cross


class FakeTrading:
    def __init__(self, held):
        self.held, self.orders = held, []
    def get_clock(self):
        return NS(timestamp=datetime(2026, 12, 18, 20, 45, tzinfo=timezone.utc), is_open=True)
    def get_open_position(self, sym):
        if not self.held:
            raise bot.APIError("position does not exist")
        return NS(qty=str(self.held))
    def submit_order(self, req):
        self.orders.append(("BUY", req.qty)); return NS(id="1", status="accepted")
    def close_position(self, sym):
        self.orders.append(("SELL", self.held)); return NS(id="2", status="accepted")


class FakeData:
    def __init__(self, closes):
        self.closes = closes
    def get_stock_bars(self, req):
        bars = [NS(timestamp=datetime(2026, 1, 1, tzinfo=timezone.utc), close=c) for c in self.closes[:-1]]
        return {bot.SYMBOL: bars}
    def get_stock_latest_trade(self, req):
        return {bot.SYMBOL: NS(price=self.closes[-1])}


def test_buys_10_on_cross():
    t = FakeTrading(0)
    assert bot.run_once(t, FakeData(bullish_cross())).action == "BUY"
    assert t.orders == [("BUY", 10)]


def test_sells_all_on_cross():
    t = FakeTrading(10)
    assert bot.run_once(t, FakeData(bearish_cross())).action == "SELL"
    assert t.orders == [("SELL", 10)]


def test_dry_run_places_nothing():
    t = FakeTrading(0)
    bot.run_once(t, FakeData(bullish_cross()), dry_run=True)
    assert t.orders == []
