"""花费断路器：预算通知（Pub/Sub）里原价花费 ≥ 上限×TRIP_RATIO 时，删除项目里所有虚拟机和磁盘，并写 gh-spend-ok=0。
每次收到通知都把最新花费和时间写进项目元数据 gh-spend、gh-spend-at，工作流开机前读它做第二道检查。"""
import base64, json, os, time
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
        agg = s.get(f"{API}/aggregated/{kind}").json().get("items", {})
        for zone, v in agg.items():
            for r in v.get(kind, []):
                z = zone.split("/")[-1]
                print("delete", kind, z, r["name"])
                s.delete(f"{API}/zones/{z}/{kind}/{r['name']}")


@functions_framework.cloud_event
def on_budget(ev):
    msg = json.loads(base64.b64decode(ev.data["message"]["data"]).decode())
    cost, cap = float(msg.get("costAmount", 0)), float(msg.get("budgetAmount", 0))
    s = _s()
    tripped = cap > 0 and cost >= cap * RATIO
    _set_meta(s, {"gh-spend": f"{cost:.2f}", "gh-spend-at": str(int(time.time())), **({"gh-spend-ok": "0"} if tripped else {})})
    print(json.dumps({"cost": cost, "cap": cap, "tripped": tripped}))
    if tripped:
        kill_all(s)
