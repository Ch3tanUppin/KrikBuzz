"""Run against a disposable demo database. Requires requests and websocket-client."""
import os, time, uuid, json
from concurrent.futures import ThreadPoolExecutor
import requests, websocket

base = os.getenv("BASE", "http://127.0.0.1:8097")
api = base + "/api/"
match = api + "matches/demo/"
client = requests.Session()
assert client.get(api+"health").json() == {"status":"ok"}
assert client.get(api+"matches/nope/balls").status_code == 404
creds = dict(email=uuid.uuid4().hex+"@example.org", name="Test fan", password="Test-run-123", role="admin")
user = client.post(api+"auth/signup",json=creds).json()["user"]
assert user["role"] == "fan"
token = client.post(api+"auth/login",json=creds).json()["token"]
client.headers["Authorization"] = "Bearer "+token
def post(route, data, code=200):
    r = client.post(match+route,json=data)
    assert r.status_code == code, (route,r.status_code,r.text)
    return r.json()
post("simulate",{},403)
post("chat",dict(text="you idiot"),422)
for cheer in ["What a match!", "Come on Chennai!", "Mumbai fans here?", "Love a close finish."]:
    post("chat",dict(text=cheer))
post("chat",dict(text="Again"),429)
assert post("ask",dict(question="Who is the top scorer?"))["answer"]
def latest():
    return client.get(api+"matches").json()[0]["score"]
b = latest()
while b["ball"] >= 5 or b["ended"]:
    time.sleep(1)
    b = latest()
nxt = b["over"] == 5
pick = dict(innings=b["innings"]+nxt,over=1 if nxt else b["over"]+1,bucket="0-5")
post("predictions",pick)
post("predictions",pick,409)
post("predictions",dict(innings=b["innings"],over=b["over"],bucket="11+"),409)
assert client.get(match+"leaderboard").ok
def connect(seq):
    return websocket.create_connection(base.replace("http","ws",1)+"/ws?matchId=demo&since="+str(seq),timeout=10)
def read(ws):
    while True:
        msg=json.loads(ws.recv())
        if msg["type"]=="ball":
            return msg["seq"],time.time()*1000-msg["time"]
with ThreadPoolExecutor(50) as pool:
    sockets=list(pool.map(connect,[latest()["seq"]]*50))
    start=latest()["seq"]
    def measure(ws):
        results=[]
        while len(results)<3:
            seq,delay=read(ws)
            if seq>start:
                assert seq==start+len(results)+1
                results.append(delay)
        return max(results)
    worst=max(pool.map(measure,sockets))
    print("50 sockets x 3 deliveries, worst ms",worst)
    assert worst<1000
    list(pool.map(lambda ws:ws.close(),sockets))
ws=connect(start)
expected=client.get(match+"balls?since="+str(start)).json()["balls"]
for ball in expected:
    assert read(ws)[0]==ball["seq"]
assert read(ws)[0]==expected[-1]["seq"]+1
ws.close()
print("Contract passed")
