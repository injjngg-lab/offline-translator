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


out = ["# 语料探查", ""]
out += ["## 噪声 / 背景声"]
for repo in ["FluidInference/musan", "JST-SUPERB/MUSAN-noise_unit_part1", "Codec-SUPERB/musan_noise", "ashraq/esc50",
             "danavery/urbansound8K", "agkphysics/AudioSet", "philgzl/demand", "Myrkur/DEMAND", "kabir5297/DEMAND",
             "Kabir5297/demand_noise", "JorisCos/wham_noise", "speechbrain/wham_noise", "edinburghcstr/demand",
             "DTU54DL/demand", "jonathandinu/demand", "tencent/realman-noise"]:
    out.append(repo_info(repo))
out += ["", "### 搜索"] + search("demand noise") + search("musan") + search("wham noise") + search("background noise") + search("babble noise")
z = get("https://zenodo.org/api/records/1227121")
if "_error" in z:
    out.append(f"- zenodo DEMAND：{z['_error']}")
else:
    out.append("- zenodo DEMAND 文件：" + ", ".join(f"{f['key']}({f['size'] / 1e6:.0f}MB)" for f in z.get("files", [])))
r = get("https://api.github.com/repos/karolpiczak/ESC-50")
out.append(f"- github ESC-50：size {r.get('size')} KB, {r.get('_error', '')}")

out += ["", "## 老挝语真人"]
for repo in ["google/fleurs", "fixie-ai/common_voice_17_0", "mozilla-foundation/common_voice_17_0", "fsicoli/common_voice_19_0",
             "WueNLP/sib-fleurs", "BuzzASR/lao", "SEACrowd/lao_spoken", "openslr/openslr"]:
    out.append(repo_info(repo))
out.append(first_rows("google/fleurs", "lo_la", "test"))
out.append(first_rows("fixie-ai/common_voice_17_0", "lo", "test"))
out += ["", "### 搜索"] + search("lao speech") + search("lao asr") + search("lao audio") + search("laos") + search("lao_la")

out += ["", "## 带人工中文参考的语音翻译 / 中文源语音"]
for repo in ["fixie-ai/covost2", "facebook/covost2", "junnei/covost2", "BSTC/bstc", "Lingua-Libre/bstc",
             "google/fleurs", "mozilla-foundation/common_voice_17_0"]:
    out.append(repo_info(repo))
for c, s in [("en_zh-CN", "test"), ("zh-CN_en", "test"), ("ja_en", "test")]:
    out.append(first_rows("fixie-ai/covost2", c, s))
out += ["", "### 搜索"] + search("speech translation chinese") + search("bstc") + search("st zh") + search("covost2") \
    + search("speech translation japanese chinese") + search("korean chinese speech translation") \
    + search("vietnamese chinese speech") + search("thai chinese speech translation") + search("gigast") + search("fleurs zh")
print("\n".join(out))
