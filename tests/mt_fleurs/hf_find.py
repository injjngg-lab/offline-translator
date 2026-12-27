"""mt-fleurs 工作流用：在 HF 搜 GGUF 仓库，打印要下载的文件（repo/resolve/main/文件名）；
指定量化档时只认和默认配置同一个仓库（有 Q4_K_M 的那个），没有这个档就打印 "REQ <源格式> <地址>" 让工作流自己量化。
用法：hf_find.py <搜索词> [量化档]"""
import json, sys, urllib.request, urllib.parse
q = sys.argv[1]
pref = [sys.argv[2]] if len(sys.argv) > 2 and sys.argv[2] else ["Q4_K_M", "Q4_K_S", "Q5_K_M", "Q5_K_S", "Q4_0", "Q6_K", "Q8_0"]
repos = json.load(urllib.request.urlopen("https://huggingface.co/api/models?" + urllib.parse.urlencode(
    {"search": q, "filter": "gguf", "sort": "downloads", "limit": 20}), timeout=30))
# 仓库名正好等于搜索词（或 搜索词-GGUF）的排最前：免得按下载量先拿到同名微调版（如 gemma-4-E4B-it-GGUF 搜到 …-Artemis-GGUF）
_q = q.lower()
repos.sort(key=lambda m: m["id"].split("/")[-1].lower() not in (_q, _q + "-gguf"))
for m in repos:
    repo = m["id"]
    try:
        files = json.load(urllib.request.urlopen(f"https://huggingface.co/api/models/{repo}/tree/main", timeout=30))
    except Exception as e:
        print(f"# {repo}: {e}", file=sys.stderr); continue
    names = [x["path"] for x in files if x["path"].endswith(".gguf") and "-of-" not in x["path"] and "mmproj" not in x["path"].lower()]
    print(f"# {repo}: {names}", file=sys.stderr)
    if len(pref) == 1 and not any("q4_k_m" in n.lower() for n in names):
        continue   # 指定量化档时只认和默认配置同一个仓库（有 Q4_K_M 的那个），免得换成别的版本
    for qq in pref:
        hit = [n for n in names if qq.lower() in n.lower()]
        if hit:
            print(f"{repo}/resolve/main/{hit[0]}"); sys.exit(0)
    if len(pref) == 1:   # 同一仓库没有这个量化档：拿它的 F16/BF16/Q8_0 自己量化
        for qq in ["f16", "bf16", "q8_0"]:
            hit = [n for n in names if f".{qq}." in n.lower() or f"-{qq}." in n.lower()]
            if hit:
                print(f"REQ {qq} {repo}/resolve/main/{hit[0]}"); sys.exit(0)
