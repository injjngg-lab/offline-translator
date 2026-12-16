"""看上下文的亲密程度打分（D-009；App 里 mt/ContextScorer.kt 的对照实现）。

微调过的 multilingual-e5-small 把这句话和前面一两句一起看，给一个原始分；按语言校准成和字面打分（intimacy_score）
同一把尺的 c；入口用 max(字面分, 这个分)，热度扣分用这语言自己的 off。只对 app/src/main/assets/intimacy/ft-meta.json
里列出的语言起作用（langs 为空 = 全部不接，和以前完全一样）。

原始分来自和 App 同一份 C++ 代码（app/src/main/cpp/intimacy_core.cpp）：
  - 测试台词的分数事先算好存在 tests/bench/intimacy/ft_cache.json（make_ft_meta.py 生成；CI 秒级跑入口模拟用它）；
  - 缓存里没有的句子（比如识别结果），设了环境变量 INTIMACY_CLI（tests/host/intimacy_cli）和 INTIMACY_GGUF 就现算，
    都没有就当这句没有这个分（只用字面分）。
"""
import json
import os
import struct
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
META = ROOT / "app" / "src" / "main" / "assets" / "intimacy" / "ft-meta.json"
CACHE = Path(__file__).resolve().parent / "intimacy" / "ft_cache.json"
CTX_TURNS = 2

_meta = None
_cache = None
_cli = None


def meta():
    global _meta
    if _meta is None:
        _meta = json.loads(META.read_text(encoding="utf-8")) if META.exists() else {"langs": {}}
    return _meta


def set_meta(m):
    """调参、测试用：换一份参数（None = 重新读文件）"""
    global _meta
    _meta = m


def _clean(x):
    return str(x).replace("\t", " ").replace("\r", " ").replace("\n", " ")


def key(text, ctx):
    """缓存的键：这句话 + 前面最多两句（和 intimacy_cli 的输入一样）"""
    return "\t".join([_clean(text)] + [_clean(c) for c in list(ctx)[-CTX_TURNS:]])


def cache():
    global _cache
    if _cache is None:
        _cache = json.loads(CACHE.read_text(encoding="utf-8")) if CACHE.exists() else {}
    return _cache


def _run_cli(k):
    global _cli
    cli, gguf = os.environ.get("INTIMACY_CLI"), os.environ.get("INTIMACY_GGUF")
    if not cli or not gguf:
        return None
    if _cli is None:
        head = os.environ.get("INTIMACY_HEAD")
        if not head:  # 用 ft-meta.json 里的线性头
            head = "/tmp/intimacy_ft_head.json"
            Path(head).write_text(json.dumps(meta()["head"]), encoding="utf-8")
        _cli = subprocess.Popen([cli, gguf, head, "2"], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                                text=True, encoding="utf-8", bufsize=1)
        _cli.stdout.readline()  # {"load_ms":..}
    _cli.stdin.write(k + "\n")
    _cli.stdin.flush()
    v = float(_cli.stdout.readline())
    return None if v != v else v


def raw(text, lang, ctx):
    k = key(text, ctx)
    v = cache().get(lang, {}).get(k)
    if v is None:
        v = _run_cli(k)
        if v is not None:
            v = round(v, 5)  # 和 ft_cache.json 里存的精度一样，存回去之后两边算出来一样
            cache().setdefault(lang, {})[k] = v
    return v


def save_cache():
    """把现算的分数（缓存里原来没有的句子，比如 App 侧核对用的场景句）写回 ft_cache.json，App 侧测试和 CI 才能用同一份分数"""
    if _cache is not None:
        out = {l: {k: round(float(v), 5) for k, v in d.items()} for l, d in _cache.items()}
        CACHE.write_text(json.dumps(out, ensure_ascii=False, indent=0) + "\n", encoding="utf-8")


def enabled(lang):
    return lang in meta().get("langs", {})


def off(lang):
    """这语言接了时热度用的扣分；没接返回 None"""
    c = meta().get("langs", {}).get(lang)
    return c["off"] if c else None


# 每种语言自己的文字（码位范围）。打分模型按这语言的文字训练和校准；识别结果是别的文字时不用它的分（D-009：
# App 里老挝语还用泰语识别模型，出来的是泰文，老挝的校准套在泰文上，嘈杂录音的纯普通对话被判成人话 0→3/301）
SCRIPTS = {
    "lo": ((0x0E80, 0x0EFF),),
    "th": ((0x0E00, 0x0E7F),),
    "zh": ((0x4E00, 0x9FFF), (0x3400, 0x4DBF), (0xF900, 0xFAFF)),
    "ja": ((0x3040, 0x30FF), (0x4E00, 0x9FFF), (0x3400, 0x4DBF)),
    "ko": ((0xAC00, 0xD7AF), (0x1100, 0x11FF), (0x3130, 0x318F)),
    "en": ((0x41, 0x5A), (0x61, 0x7A), (0xC0, 0x24F)),
    "vi": ((0x41, 0x5A), (0x61, 0x7A), (0xC0, 0x24F), (0x1E00, 0x1EFF)),
}


def script_ok(text, lang):
    """这句话的字母里至少一半是这语言的文字（没有字母、或这语言没登记文字时算不符/算符合）"""
    rs = SCRIPTS.get(lang)
    if not rs:
        return True
    letters = [ord(ch) for ch in text if ch.isalpha()]
    if not letters:
        return False
    hit = sum(1 for cp in letters if any(a <= cp <= b for a, b in rs))
    return hit * 2 >= len(letters)


def score(text, lang, ctx):
    """校准分 c；这语言没接、没有分数、或这句不是这语言的文字时返回 None"""
    cal = meta().get("langs", {}).get(lang)
    if not cal:
        return None
    if not script_ok(text, lang):
        return None
    r = raw(text, lang, ctx)
    if r is None:
        return None
    r = struct.unpack("f", struct.pack("f", r))[0]  # App 里原始分是 float
    return (r - cal["q2"]) / (cal["q4"] - cal["q2"])
