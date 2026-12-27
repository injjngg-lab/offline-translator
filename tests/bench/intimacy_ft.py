"""看上下文的亲密程度打分（D-009；App 里 mt/ContextScorer.kt 的对照实现）。

微调过的小模型（multilingual-e5）把这句话和前面一两句一起看，给一个原始分；按语言校准成和字面打分（intimacy_score）
同一把尺的 c；入口用 max(字面分, 这个分)，热度扣分用这语言自己的 off。只对 app/src/main/assets/intimacy/ft-meta.json
里列出的语言起作用（langs 为空 = 全部不接，和以前完全一样）。

D-010 起可以按语言用不同的模型：ft-meta.json 顶层 model/head 是默认那份（英泰老挝中共用的 e5-small），
models 里是别的（如 "javi"：越南语专用的 e5-base，768 维）；每语可选 model（不写 = 默认那份）、veto
（上下文分低于它时这句用上下文分、不和字面分取较大的，见 dialogue_entry.Ctx.scores）和 norm（true = 打分前把这句和上文
都统一写法，见 normalize：越南语识别结果没有标点，javi 模型对标点敏感，同一句话没标点时原始分平均高 1.46、最多高 15）。

原始分来自和 App 同一份 C++ 代码（app/src/main/cpp/intimacy_core.cpp）：
  - 测试台词的分数事先算好存在 tests/bench/intimacy/ft_cache.json（按语言分，那语言用哪个模型就是哪个模型的分；
    make_ft_meta.py 生成；CI 秒级跑入口模拟用它）；
  - 缓存里没有的句子（比如识别结果），设了环境变量 INTIMACY_CLI（tests/host/intimacy_cli）和模型位置就现算，
    每个用到的模型各开一个进程：INTIMACY_MODELS_DIR（目录里放 ft-meta.json 写的各个 GGUF 文件名），
    或只给默认那份的 INTIMACY_GGUF（旧用法）。都没有就当这句没有这个分（只用字面分）。
"""
import json
import os
import struct
import subprocess
import unicodedata
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
META = ROOT / "app" / "src" / "main" / "assets" / "intimacy" / "ft-meta.json"
CACHE = Path(__file__).resolve().parent / "intimacy" / "ft_cache.json"
CTX_TURNS = 2
DEFAULT_MODEL = ""  # 每语没写 model 时用顶层 model/head 那份（和 ContextScorer.DEFAULT_MODEL 一致）

_meta = None
_cache = None
_clis = {}  # 模型名 → intimacy_cli 进程（None = 这个模型没法现算）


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


def model_of(lang):
    """这语言用哪个模型（ft-meta.json 每语的 model，不写 = 默认那份）"""
    return meta().get("langs", {}).get(lang, {}).get("model", DEFAULT_MODEL)


def model_spec(name):
    """模型名 → {"file": GGUF 文件名, "head": {w, b}}"""
    m = meta()
    if name == DEFAULT_MODEL:
        return {"file": m.get("model"), "head": m.get("head")}
    return m["models"][name]


def _gguf_path(name):
    d = os.environ.get("INTIMACY_MODELS_DIR")
    if d and (Path(d) / model_spec(name)["file"]).exists():
        return str(Path(d) / model_spec(name)["file"])
    return os.environ.get("INTIMACY_GGUF") if name == DEFAULT_MODEL else None


def _run_cli(k, name=DEFAULT_MODEL):
    cli = os.environ.get("INTIMACY_CLI")
    if not cli:
        return None
    if name not in _clis:
        gguf = _gguf_path(name)
        if not gguf:
            _clis[name] = None
        else:
            head = os.environ.get("INTIMACY_HEAD") if name == DEFAULT_MODEL else None
            if not head:  # 用 ft-meta.json 里的线性头
                head = f"/tmp/intimacy_ft_head{'-' + name if name else ''}.json"
                Path(head).write_text(json.dumps(model_spec(name)["head"]), encoding="utf-8")
            p = subprocess.Popen([cli, gguf, head, "2"], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL,
                                 text=True, encoding="utf-8", bufsize=1)
            p.stdout.readline()  # {"load_ms":..}
            _clis[name] = p
    p = _clis[name]
    if p is None:
        return None
    p.stdin.write(k + "\n")
    p.stdin.flush()
    v = float(p.stdout.readline())
    return None if v != v else v


def raw(text, lang, ctx):
    k = key(text, ctx)
    v = cache().get(lang, {}).get(k)
    if v is None:
        v = _run_cli(k, model_of(lang))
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


def veto(lang):
    """这语言的 veto（上下文分低于它时用上下文分，不和字面分取较大的）；没接或没设返回 None"""
    c = meta().get("langs", {}).get(lang)
    return c.get("veto") if c else None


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


def normalize(t):
    """统一写法（识别结果和打字的原文打出同样的分）：标点（Unicode P 类）换成空格、转小写、连续空白并成一个，
    再首字母大写、句末加句号（空句不加）。只去标点不补回去不行：模型是在带标点的台词上训的，句末没有句号的句子分数
    整体偏高（Tatoeba 校准点从 −7.3 漂到 +1.5），压字幕误触发要把扣分抬到 0.6，盲测暗示反降到 54%；补回首字母大写和
    句号后，和带标点原文的分差中位只有 0.04（字幕）/−0.12（台词）。App 里 ContextScorer.normalize 同。"""
    t = "".join(" " if unicodedata.category(ch).startswith("P") else ch for ch in str(t)).lower()
    t = " ".join(t.split())
    return t[:1].upper() + t[1:] + "." if t else t


def score(text, lang, ctx):
    """校准分 c；这语言没接、没有分数、或这句不是这语言的文字时返回 None"""
    cal = meta().get("langs", {}).get(lang)
    if not cal:
        return None
    if not script_ok(text, lang):
        return None
    if cal.get("norm"):
        text, ctx = normalize(text), [normalize(c) for c in ctx]
    r = raw(text, lang, ctx)
    if r is None:
        return None
    r = struct.unpack("f", struct.pack("f", r))[0]  # App 里原始分是 float
    return (r - cal["q2"]) / (cal["q4"] - cal["q2"])
