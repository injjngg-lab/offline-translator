#!/usr/bin/env python3
"""花费开关：开机前读断路器记下的最新花费（实例模板 gh-spend-*，见 tools/gcp/killswitch/main.py），不放行就以 1 退出。
没有读数、读数超过 24 小时没更新、读数接近上限、人工关掉（项目元数据 gh-spend-ok 不是 1）都不开机。"""
import json
import subprocess
import sys
import time


def judge(readings, meta, now):
    """readings：模板说明里的 JSON 列表；meta：项目元数据。返回不开机的原因，能开机返回空"""
    r = max(readings, key=lambda x: x["at"], default=None)
    cap = float(meta.get("gh-spend-cap") or 0)
    if r is None or now - r["at"] > 24 * 3600:
        return "没有最近 24 小时内的花费读数（断路器没在工作？），不开机"
    if meta.get("gh-spend-ok") != "1" or not r["ok"] or cap <= 0 or r["spend"] >= cap * 0.9:
        return "花费开关关着或接近上限，不开机"
    return ""


def gcloud(*a):
    return json.loads(subprocess.run(["gcloud", "compute", *a, "--format=json"], check=True, capture_output=True, text=True).stdout)


def main():
    rs = [json.loads(t["description"]) for t in gcloud("instance-templates", "list", "--filter=name~^gh-spend-")]
    meta = {i["key"]: i.get("value", "") for i in gcloud("project-info", "describe").get("commonInstanceMetadata", {}).get("items", [])}
    why = judge(rs, meta, time.time())
    r = max(rs, key=lambda x: x["at"], default=None)
    # 日志是公开的，不写金额
    print(why or f"读数是 {(time.time() - r['at']) / 60:.0f} 分钟前的，离上限还远，可以开机")
    sys.exit(1 if why else 0)


if __name__ == "__main__":
    main()
