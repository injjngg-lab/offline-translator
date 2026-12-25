"""断路器检查（不连谷歌云）：python3 tools/gcp/killswitch/test_main.py"""
import base64, datetime, json, os, sys, types

os.environ["PROJECT"] = "p"
ff = types.ModuleType("functions_framework")
ff.cloud_event = lambda f: f
mods = {"functions_framework": ff}
for n in ("google", "google.auth", "google.auth.transport", "google.auth.transport.requests"):
    mods[n] = types.ModuleType(n)
mods["google"].auth = mods["google.auth"]
mods["google.auth.transport.requests"].AuthorizedSession = object
sys.modules.update(mods)
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import main  # noqa: E402


class R:
    def __init__(self, j=None, code=200):
        self.j, self.status_code = j or {}, code

    def json(self):
        return self.j

    def raise_for_status(self):
        if self.status_code >= 400:
            raise RuntimeError(self.status_code)


class S:
    def __init__(self, meta_code=200, list_code=200):
        self.log, self.mc, self.lc = [], meta_code, list_code

    def get(self, u):
        for k in ("instances", "disks"):
            if u.endswith("aggregated/" + k):
                return R({"items": {"zones/z1": {k: [{"name": k + "1"}]}, "zones/z2": {}}}, self.lc)
        return R({"commonInstanceMetadata": {"fingerprint": "f", "items": [{"key": "gh-spend-ok", "value": "1"}, {"key": "x", "value": "y"}]}})

    def delete(self, u):
        self.log.append("del " + u.split("/zones/")[1])
        return R()

    def post(self, u, json):
        self.log.append({i["key"]: i["value"] for i in json["items"]})
        return R(code=self.mc)


def fire(s, cost, age_h=0.0):
    main._s = lambda: s
    t = datetime.datetime.now(datetime.timezone.utc) - datetime.timedelta(hours=age_h)
    d = base64.b64encode(json.dumps({"costAmount": cost, "budgetAmount": 256}).encode()).decode()
    ev = types.SimpleNamespace(data={"message": {"data": d, "publishTime": t.isoformat().replace("+00:00", "Z")}})
    try:
        main.on_budget(ev)
        return True
    except RuntimeError:
        return False


s = S(); assert fire(s, 48.4) and len(s.log) == 1 and s.log[0]["gh-spend"] == "48.40" and s.log[0]["gh-spend-ok"] == "1" and s.log[0]["x"] == "y"
s = S(); assert fire(s, 250) and s.log[:2] == ["del z1/instances/instances1", "del z1/disks/disks1"] and s.log[2]["gh-spend-ok"] == "0"
s = S(meta_code=403); assert not fire(s, 250) and s.log[0].startswith("del "), "写不了元数据也必须先停机"
s = S(list_code=403); assert not fire(s, 250), "列不出机器要报错重试"
s = S(); assert fire(s, 5, age_h=5) and not s.log, "积压的旧通知不能盖掉新读数"
print("断路器检查通过")
