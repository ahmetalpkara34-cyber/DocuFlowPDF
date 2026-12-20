"""AAPL moving-average crossover bot for an Alpaca PAPER account.

Usage:
  python bot.py --once          # check the market right now, act, log, exit
  python bot.py --once --dry-run  # same, but never place an order
  python bot.py                 # run forever: every trading day, 15 min before the close
"""
import argparse
import logging
import os
import sys
import time
from datetime import datetime, timedelta, timezone

from dotenv import load_dotenv
from alpaca.common.exceptions import APIError
from alpaca.data.enums import DataFeed
from alpaca.data.historical import StockHistoricalDataClient
from alpaca.data.requests import StockBarsRequest, StockLatestTradeRequest
from alpaca.data.timeframe import TimeFrame
from alpaca.trading.client import TradingClient
from alpaca.trading.enums import OrderSide, TimeInForce
from alpaca.trading.requests import MarketOrderRequest

from strategy import SLOW, decide

SYMBOL = "AAPL"
BUY_QTY = 10
MINUTES_BEFORE_CLOSE = 15
HERE = os.path.dirname(os.path.abspath(__file__))
LOG_FILE = os.path.join(HERE, "trades.log")

log = logging.getLogger("bot")


def setup_logging():
    fmt = logging.Formatter("%(asctime)s | %(levelname)s | %(message)s", "%Y-%m-%d %H:%M:%S")
    log.setLevel(logging.INFO)
    for h in (logging.FileHandler(LOG_FILE), logging.StreamHandler(sys.stdout)):
        h.setFormatter(fmt)
        log.addHandler(h)


def load_clients():
    load_dotenv(os.path.join(HERE, ".env"))
    key, secret = os.getenv("ALPACA_API_KEY"), os.getenv("ALPACA_SECRET_KEY")
    if not key or not secret:
        sys.exit("Missing ALPACA_API_KEY / ALPACA_SECRET_KEY. Copy .env.example to .env and fill them in.")
    # Paper trading only. Never use a live account: paper=True is hard-coded, there is no switch.
    trading = TradingClient(key, secret, paper=True)
    data = StockHistoricalDataClient(key, secret)
    return trading, data


def daily_closes(data, today):
    """Daily closes oldest -> newest; the last value is today's (latest trade price)."""
    start = today - timedelta(days=SLOW * 2 + 30)  # enough calendar days for 51+ trading days
    bars = data.get_stock_bars(StockBarsRequest(
        symbol_or_symbols=SYMBOL, timeframe=TimeFrame.Day, start=start, feed=DataFeed.IEX,
    ))[SYMBOL]
    closes = [(b.timestamp.date(), float(b.close)) for b in bars]
    # 15 min before the close today's daily bar is not final: use the latest trade as today's close.
    last = float(data.get_stock_latest_trade(
        StockLatestTradeRequest(symbol_or_symbols=SYMBOL, feed=DataFeed.IEX))[SYMBOL].price)
    if closes and closes[-1][0] == today:
        closes[-1] = (today, last)
    else:
        closes.append((today, last))
    return [c for _, c in closes]


def position_qty(trading):
    try:
        return float(trading.get_open_position(SYMBOL).qty)
    except APIError:
        return 0.0  # no position


def run_once(trading, data, dry_run=False):
    clock = trading.get_clock()
    today = clock.timestamp.date()
    closes = daily_closes(data, today)
    qty = position_qty(trading)
    sig = decide(closes, qty)

    log.info("%s price=%.2f SMA20=%.2f SMA50=%.2f (yesterday %.2f/%.2f) held=%g -> %s: %s",
             SYMBOL, closes[-1], sig.fast_today, sig.slow_today,
             sig.fast_yesterday, sig.slow_yesterday, qty, sig.action, sig.reason)

    if sig.action == "HOLD":
        return sig
    if dry_run:
        log.info("DRY RUN: would %s, no order sent", sig.action)
        return sig
    if not clock.is_open:
        log.warning("Market is closed; %s order will wait for the next open", sig.action)

    if sig.action == "BUY":
        order = trading.submit_order(MarketOrderRequest(
            symbol=SYMBOL, qty=BUY_QTY, side=OrderSide.BUY, time_in_force=TimeInForce.DAY))
        log.info("ORDER BUY %d %s submitted (id=%s, status=%s)", BUY_QTY, SYMBOL, order.id, order.status)
    else:
        order = trading.close_position(SYMBOL)
        log.info("ORDER SELL all %s submitted (id=%s, status=%s)", SYMBOL, order.id, order.status)
    return sig


def run_forever(trading, data, dry_run=False):
    log.info("Bot started (paper). Checking %s every trading day %d min before the close.",
             SYMBOL, MINUTES_BEFORE_CLOSE)
    last_run_day = None
    while True:
        try:
            clock = trading.get_clock()
            now = clock.timestamp
            if clock.is_open:
                target = clock.next_close - timedelta(minutes=MINUTES_BEFORE_CLOSE)
                if now >= target and last_run_day != now.date():
                    run_once(trading, data, dry_run)
                    last_run_day = now.date()
                    wait = (clock.next_close - now).total_seconds() + 60
                else:
                    wait = (target - now).total_seconds() if now < target else 60
            else:
                wait = (clock.next_open - now).total_seconds() + 60
            wait = max(30, min(wait, 6 * 3600))  # re-check at least every 6h
            log.info("Next check in %.0f min", wait / 60)
            time.sleep(wait)
        except KeyboardInterrupt:
            log.info("Bot stopped by user")
            return
        except Exception:
            log.exception("Error during check; retrying in 5 minutes")
            time.sleep(300)


def main():
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--once", action="store_true", help="check once now and exit")
    p.add_argument("--dry-run", action="store_true", help="never place orders, only log decisions")
    args = p.parse_args()
    setup_logging()
    trading, data = load_clients()
    acct = trading.get_account()
    log.info("Connected to PAPER account %s | cash=$%s equity=$%s", acct.account_number, acct.cash, acct.equity)
    if args.once:
        run_once(trading, data, args.dry_run)
    else:
        run_forever(trading, data, args.dry_run)


if __name__ == "__main__":
    main()
