"""Quick backtest of the crossover rules on AAPL daily data from Alpaca (needs .env keys).

  python backtest.py --years 5
"""
import argparse
from datetime import datetime, timedelta, timezone

from alpaca.data.enums import DataFeed
from alpaca.data.requests import StockBarsRequest
from alpaca.data.timeframe import TimeFrame

from bot import SYMBOL, BUY_QTY, load_clients
from strategy import SLOW, decide


def backtest(dates, closes, qty_per_trade=BUY_QTY):
    held, cash, trades = 0, 0.0, []
    for i in range(SLOW + 1, len(closes) + 1):
        sig = decide(closes[:i], held)
        price = closes[i - 1]
        if sig.action == "BUY":
            held, cash = qty_per_trade, cash - qty_per_trade * price
            trades.append((dates[i - 1], "BUY", price))
        elif sig.action == "SELL":
            cash, held = cash + held * price, 0
            trades.append((dates[i - 1], "SELL", price))
    return trades, cash + held * closes[-1], held


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--years", type=int, default=5)
    a = p.parse_args()
    _, data = load_clients()
    start = datetime.now(timezone.utc) - timedelta(days=365 * a.years)
    bars = data.get_stock_bars(StockBarsRequest(
        symbol_or_symbols=SYMBOL, timeframe=TimeFrame.Day, start=start, feed=DataFeed.IEX))[SYMBOL]
    dates = [b.timestamp.date() for b in bars]
    closes = [float(b.close) for b in bars]
    trades, pnl, held = backtest(dates, closes)
    for d, act, px in trades:
        print(f"{d}  {act:4}  {BUY_QTY} @ ${px:.2f}")
    print(f"\n{len(trades)} trades, still holding {held}, P&L ${pnl:,.2f} "
          f"(buy & hold {BUY_QTY} shares: ${BUY_QTY * (closes[-1] - closes[SLOW]):,.2f})")


if __name__ == "__main__":
    main()
