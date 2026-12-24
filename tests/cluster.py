"""Check cross-node fan-out and replay through the Compose gateway."""
import json
import os
import time
from concurrent.futures import ThreadPoolExecutor

import requests
import websocket

base = os.getenv("BASE", "http://127.0.0.1:8098")
api = base + "/api/matches"
seq = requests.get(api, timeout=10).json()[0]["score"]["seq"]

def open_socket(_):
    return websocket.create_connection(
        base.replace("http", "ws", 1) + f"/ws?matchId=demo&since={seq}",
        timeout=12)

def measure(ws):
    received = []
    previous = seq
    while len(received) < 3:
        event = json.loads(ws.recv())
        if event["type"] != "ball":
            continue
        assert event["seq"] == previous + 1
        previous += 1
        if previous > cutoff:
            received.append(time.time()*1000-event["time"])
    return max(received)

with ThreadPoolExecutor(50) as pool:
    sockets = list(pool.map(open_socket, range(50)))
    nodes = {s.getheaders().get("x-match-node") for s in sockets}
    print("Gateway nodes", len(nodes))
    assert len(nodes) == 2
    cutoff = requests.get(api, timeout=10).json()[0]["score"]["seq"]
    maximum = max(pool.map(measure, sockets))
    print("Worst ms", maximum)
    assert maximum < 1000
    list(pool.map(lambda ws: ws.close(), sockets))
report = requests.get(api+"/demo/summary", timeout=10).json()
if report.get("innings"):
    assert len(report["highlights"]) == 3
    print(report)
