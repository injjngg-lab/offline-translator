"""花费断路器：预算通知（Pub/Sub）里原价花费 ≥ 上限×TRIP_RATIO 时，删除项目里所有虚拟机和磁盘，并写 gh-spend-ok=0。
每次收到通知都把最新花费和时间写进项目元数据 gh-spend、gh-spend-at，工作流开机前读它做第二道检查。
先删机器再写元数据：写元数据失败（12-25 踩过：缺权限）不能挡住停机。"""
import base64, datetime, json, os, time
import functions_framework
import google.auth
from google.auth.transport.requests import AuthorizedSession

P = os.environ["PROJECT"]
RATIO = float(os.environ.get("TRIP_RATIO", "0.95"))
API = f"https://compute.googleapis.com/compute/v1/projects/{P}"


def _s():
    cred, _ = google.auth.default(scopes=["https://www.googleapis.com/auth/cloud-platform"])
    return AuthorizedSession(cred)


def _set_meta(s, kv):
    info = s.get(API).json()
    md = info.get("commonInstanceMetadata", {})
    items = {i["key"]: i.get("value", "") for i in md.get("items", [])}
    items.update(kv)
    body = {"fingerprint": md.get("fingerprint"), "items": [{"key": k, "value": v} for k, v in items.items()]}
    s.post(API + "/setCommonInstanceMetadata", json=body).raise_for_status()


def kill_all(s):
    for kind in ("instances", "disks"):
        r0 = s.get(f"{API}/aggregated/{kind}")
        r0.raise_for_status()   # 列不出来要报错重试，不能当成“没有机器”
        agg = r0.json().get("items", {})
        for zone, v in agg.items():
            for r in v.get(kind, []):
                z = zone.split("/")[-1]
                d = s.delete(f"{API}/zones/{z}/{kind}/{r['name']}")
                print("delete", kind, z, r["name"], d.status_code)   # 磁盘还挂着时会删不掉，跟着机器一起删


def _age_h(msg):
    """这条通知发出多久了（小时）；没有时间就当是刚发的"""
    t = msg.get("publishTime") or msg.get("publish_time")
    return (time.time() - datetime.datetime.fromisoformat(t.replace("Z", "+00:00")).timestamp()) / 3600 if t else 0


@functions_framework.cloud_event
def on_budget(ev):
    if _age_h(ev.data["message"]) > 2:   # 积压的旧通知：花费只会更低，写进去会盖掉新读数，直接丢掉（正常约半小时来一条新的）
        return print("旧通知，跳过")
    msg = json.loads(base64.b64decode(ev.data["message"]["data"]).decode())
    cost, cap = float(msg.get("costAmount", 0)), float(msg.get("budgetAmount", 0))
    s = _s()
    tripped = cap > 0 and cost >= cap * RATIO
    print(json.dumps({"cost": cost, "cap": cap, "tripped": tripped}))
    if tripped:
        kill_all(s)
    _set_meta(s, {"gh-spend": f"{cost:.2f}", "gh-spend-at": str(int(time.time())), **({"gh-spend-ok": "0"} if tripped else {})})
