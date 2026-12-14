"""一次性探查：CI 上查候选语料（噪声库、老挝语真人、带人工中文参考的语音翻译集）是否能下、多大、什么字段。
输出 markdown 到 stdout。本地代理拦 huggingface.co，所以放 CI 跑（speech-e2e-discover.yml）。"""
import json
import sys
import urllib.parse
import urllib.request

HF = "https://huggingface.co"
DS = "https://datasets-server.huggingface.co"


def get(url, raw=False):
    try:
        req = urllib.request.Request(url, headers={"User-Agent": "speech-e2e-discover"})
        with urllib.request.urlopen(req, timeout=60) as r:
            b = r.read()
        return b if raw else json.loads(b)
    except Exception as e:  # noqa
        return {"_error": f"{type(e).__name__}: {e}"[:300]}


def repo_info(repo):
    info = get(f"{HF}/api/datasets/{repo}")
    if "_error" in info:
        return f"- **{repo}**：打不开 {info['_error']}"
    gated = info.get("gated")
    files = get(f"{HF}/api/datasets/{repo}/tree/main?recursive=true&expand=false")
    tot, n, exts = 0, 0, {}
    if isinstance(files, list):
        for f in files:
            if f.get("type") == "file":
                n += 1
                tot += f.get("size") or 0
                e = f["path"].rsplit(".", 1)[-1] if "." in f["path"] else ""
                exts[e] = exts.get(e, 0) + 1
    cfg = get(f"{DS}/splits?dataset={urllib.parse.quote(repo)}")
    sp = []
    if isinstance(cfg, dict) and "splits" in cfg:
        for s in cfg["splits"][:40]:
            sp.append(f"{s['config']}/{s['split']}")
    lic = (info.get("cardData") or {}).get("license")
    return (f"- **{repo}**：gated={gated} 许可={lic} 文件 {n} 个 {tot / 1e9:.2f} GB 扩展名 {exts}\n"
            f"  - 配置/切分（前 40）：{', '.join(sp) or cfg.get('_error', cfg.get('error', '无'))}")


def first_rows(repo, config, split):
    r = get(f"{DS}/first-rows?dataset={urllib.parse.quote(repo)}&config={urllib.parse.quote(config)}&split={split}")
    if "rows" not in r:
        return f"  - first-rows {config}/{split}：{r.get('_error') or r.get('error')}"
    feats = [f["name"] for f in r.get("features", [])]
    row = r["rows"][0]["row"] if r["rows"] else {}
    ex = {k: (str(v)[:120]) for k, v in row.items() if not isinstance(v, (list, dict))}
    return f"  - {config}/{split} 字段 {feats}；首行 {json.dumps(ex, ensure_ascii=False)}"


def search(q, n=40):
    r = get(f"{HF}/api/datasets?search={urllib.parse.quote(q)}&limit={n}&full=false")
    if not isinstance(r, list):
        return [f"- 搜索 {q} 失败 {r}"]
    return [f"- {d['id']}（下载 {d.get('downloads')}，gated={d.get('gated')}）" for d in r]


out = ["# 语料探查（第 2 轮）", ""]
for repo in ["KitTzk/lao_stt_training_data", "Phonepadith/laos-speech-dataset", "aidctech/laos-speech-dataset",
             "SiangLao/lao-asr-thesis-dataset", "shunyalabs/lao-speech-dataset", "jbdc1/lao_asr_merged",
             "laosweed/lao-data-speech", "superfish1021/lao-speech-dataset", "Phonepadith/laos-long-content",
             "chimechallenge/chime3-background-noise", "FluidInference/musan", "philgzl/demand", "ashraq/esc50",
             "Myrtle/CAIMAN-ASR-BackgroundNoise", "montaseri/wham-noise-subset-sharded", "fixie-ai/covost2"]:
    out.append(repo_info(repo))
    cfg = get(f"{DS}/splits?dataset={urllib.parse.quote(repo)}")
    for sp in (cfg.get("splits") or [])[:3] if isinstance(cfg, dict) else []:
        out.append(first_rows(repo, sp["config"], sp["split"]))
cv = get(f"{DS}/splits?dataset=fixie-ai/common_voice_17_0")
out.append("- fixie CV17 含 lo：" + str([f"{x['config']}/{x['split']}" for x in cv.get("splits", []) if x["config"] in ("lo", "th", "vi", "zh-CN", "ja", "ko")]))
cov = get(f"{DS}/splits?dataset=fixie-ai/covost2")
out.append("- covost2 含 zh：" + str([f"{x['config']}/{x['split']}" for x in cov.get("splits", []) if "zh" in x["config"] or "ja" in x["config"]]))
t = get(f"{HF}/api/datasets/FluidInference/musan/tree/main?recursive=true")
if isinstance(t, list):
    dirs = {}
    for f in t:
        d = "/".join(f["path"].split("/")[:2])
        dirs[d] = dirs.get(d, 0) + 1
    out.append("- musan 目录：" + json.dumps(dirs, ensure_ascii=False))
t = get(f"{HF}/api/datasets/chimechallenge/chime3-background-noise/tree/main?recursive=true")
if isinstance(t, list):
    out.append("- chime3 文件：" + ", ".join(f"{f['path']}({(f.get('size') or 0) / 1e6:.0f}MB)" for f in t[:60]))
print("\n".join(out))
