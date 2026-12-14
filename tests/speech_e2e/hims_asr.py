"""印地语(hi)/马来语(ms)离线识别候选模型实测：sherpa-onnx 2.0.4、按 App 方式切段，和现用 Omnilingual 300M/1B 对照。

数据：release speech-e2e 的 real-{hi,ms}.tar.gz（解开是 {lang}/manifest.jsonl + wav/），每个语料最多 --limit 句（固定种子，
与 e2e_bench.load_items 相同的抽样），干净录音（不加外放/底噪），app_chain.vad_segments 切段后逐段识别、cleanup、join_recognized。

子命令（CI 工作流 .github/workflows/speech-e2e-hims-asr.yml 依次调用）：
  plan   ：按候选列表算出要跑哪些作业组（matrix）
  fetch  ：下载 / 转换候选模型到 models/<候选名>/（k2-fsa 官方包、Hugging Face 第三方 sherpa 包、HF Whisper 微调转换、Omnilingual 加文字偏置）
  bench  ：逐个候选识别，写明细 jsonl（每句一行 + 每个候选一行 meta：大小、加载耗时、加载失败原因）
  report ：合并明细 → hims-asr-report.md / hims-asr-summary.json
  pack   ：把候选模型目录打包成 asr-<候选名>.tar.bz2（以后 App 下载用）

打分：词错误率（WER）+ 字错误率（CER，去空格按字符）。印地语打分前两边都做规范化：NFKC、去 nukta(U+093C)、ँ→ं、去 ZWJ/ZWNJ。
"""
import argparse
import collections
import json
import os
import re
import shutil
import subprocess
import sys
import time
import unicodedata
from pathlib import Path

import numpy as np

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import app_chain as ac  # noqa: E402

SR = 16000
K2 = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models"
LANG_ZH = {"hi": "印地语", "ms": "马来语", "lo": "老挝语"}

# ---------------------------------------------------------------- 候选模型
# kind：omni / nemo_ctc / zip_tdt / zip_ctc / whisper / moonshine / online_tdt
# src：k2:<官方包名> | hf:<repo>[/<子目录>] | whisper-hf:<repo>（转换）
# group：CI 作业组（同组在一个作业里依次跑）
C = {}


def cand(key, langs, kind, src, group, note, ctrl=False, **opts):
    C[key] = dict(key=key, langs=langs, kind=kind, src=src, group=group, note=note, ctrl=ctrl, opts=opts)


# 对照：App 现用
cand("omni300", ["hi", "ms", "lo"], "omni", "k2:" + ac.M_OMNI_300M, {"hi": "hi1", "ms": "ms", "lo": "lo"},
     "App 现用标准档：Meta Omnilingual ASR 300M CTC v2 int8（1600 语）", ctrl=True)
cand("omni1b", ["hi", "ms", "lo"], "omni", "k2:" + ac.M_OMNI_1B, {"hi": "hi1", "ms": "ms", "lo": "lo"},
     "App 现用高质量档：Omnilingual 1B CTC v2 int8", ctrl=True)
cand("omni300-deva", ["hi"], "omni", "k2:" + ac.M_OMNI_300M, {"hi": "hi1"},
     "Omnilingual 300M + 输出层加偏置：只许天城文/拉丁字母/标点（压掉乌尔都文、古吉拉特文等）", bias="deva")
cand("omni1b-deva", ["hi"], "omni", "k2:" + ac.M_OMNI_1B, {"hi": "hi1"},
     "Omnilingual 1B + 同样的天城文偏置", bias="deva")
# 印地语
cand("indicconf-hi", ["hi"], "nemo_ctc", "hf:daxpatel235/sherpa-onnx-indicconformer-hi-ctc-int8", {"hi": "hi1"},
     "AI4Bharat IndicConformer 印地语 CTC（第三方 sherpa 转换，只留印地语输出层，int8），MIT",
     inc=[r"int8\.onnx$", r"tokens\.txt$"])
cand("shruti-hi", ["hi"], "moonshine", "hf:udgamlabs/Shruti-ONNX/hi/sherpa-onnx", {"hi": "hi1"},
     "UDGAM Shruti 印地语（Moonshine 结构 55M，印英夹杂，4-bit 权重），Apache-2.0", inc=[r"\.onnx$", r"tokens\.txt$"])
cand("lekhan-hi", ["hi"], "online_tdt", "hf:Henil1/indic-lekhan/640ms", {"hi": "hi1"},
     "indic-lekhan 流式 Zipformer 26M（IndicVoices/Kathbath/Shrutilipi 训练，印地语专用 joiner，640ms 块），CC-BY-4.0",
     inc=[r"^encoder\.int8\.onnx$", r"^decoder\.int8\.onnx$", r"^joiner-hi\.int8\.onnx$", r"^tokens\.txt$"])
cand("indicconf600-hi", ["hi"], "nemo_ctc", "hf:Sporer/sherpa-onnx-indic-conformer-600m-ctc-hi-int8", {"hi": "hi2"},
     "AI4Bharat IndicConformer 600M 多语 CTC 支（第三方 sherpa 转换，印地语词表掩码，int8），MIT",
     inc=[r"int8\.onnx$", r"tokens\.txt$"])
cand("whisper-hi-base", ["hi"], "whisper", "whisper-hf:vasista22/whisper-hindi-base", {"hi": "hi2"},
     "vasista22 Whisper base 印地语微调（Vistaar），本工作流转换 int8，Apache-2.0", base="base")
cand("whisper-hi-small", ["hi"], "whisper", "whisper-hf:vasista22/whisper-hindi-small", {"hi": "hi2"},
     "vasista22 Whisper small 印地语微调（Vistaar：GramVaani/ULCA/Shrutilipi/FLEURS 训练），本工作流转换 int8，Apache-2.0",
     base="small")
cand("whisper-hi-medium", ["hi"], "whisper", "whisper-hf:vasista22/whisper-hindi-medium", {"hi": "hi2"},
     "vasista22 Whisper medium 印地语微调（同上），本工作流转换 int8，Apache-2.0", base="medium")
cand("whisper-hi-small-pad30", ["hi"], "whisper", "whisper-hf:vasista22/whisper-hindi-small", {"hi": "hi2"},
     "同 whisper-hi-small，但每段补静音到 30 秒再识别（和 HF 训练时一致，编码器更慢）", base="small",
     dir="whisper-hi-small", tail=3000)
# 马来语
cand("scicom-tdt", ["ms"], "zip_tdt", "hf:Scicom-intl/Tiny-Malaysian-STT-Transducer", {"ms": "ms"},
     "Scicom Tiny Malaysian STT：Zipformer 转写器 42M（马来/英/华/淡米尔，含马来西亚口语、电话音），Apache-2.0",
     inc=[r"^encoder\.int8\.onnx$", r"^decoder\.int8\.onnx$", r"^joiner\.int8\.onnx$", r"^tokens\.txt$"])
cand("scicom-ctc", ["ms"], "zip_ctc", "hf:Scicom-intl/Tiny-Malaysian-STT-CTC", {"ms": "ms"},
     "Scicom Tiny Malaysian STT：Zipformer CTC 37M（同上），Apache-2.0", inc=[r"^model\.int8\.onnx$", r"^tokens\.txt$"])
cand("whisper-turbo", ["ms", "hi", "lo"], "whisper", "k2:sherpa-onnx-whisper-turbo", {"ms": "ms", "hi": "hi1", "lo": "lo"},
     "OpenAI Whisper large-v3-turbo（k2 官方 int8；以前 FLEURS 马来语最好；印地语以前被 sherpa 每秒 6 词元上限截断，这次放开）")
for nm, repo, base in [("tiny", "mesolitica/malaysian-whisper-tiny", "tiny"),
                       ("base", "mesolitica/malaysian-whisper-base", "base"),
                       ("small-v3", "mesolitica/malaysian-whisper-small-v3", "small"),
                       ("medium-v2", "mesolitica/malaysian-whisper-medium-v2", "medium"),
                       ("turbo-v3", "mesolitica/Malaysian-whisper-large-v3-turbo-v3", "turbo")]:
    cand(f"mswhisper-{nm}", ["ms"], "whisper", f"whisper-hf:{repo}", {"ms": "ms"},
         f"mesolitica Malaysian Whisper {nm}（马来西亚口语/混语大规模微调），本工作流转换 int8", base=base)
cand("mswhisper-small-v3-pad30", ["ms"], "whisper", "whisper-hf:mesolitica/malaysian-whisper-small-v3", {"ms": "ms"},
     "同 mswhisper-small-v3，但每段补静音到 30 秒再识别", base="small", dir="mswhisper-small-v3", tail=3000)

# 老挝语（12-14 用户：老挝语用真人+合成测试优化）。App 现在用泰语 Zipformer 识别老挝语（输出泰文，打分时换写成老挝文）
cand("zipth", ["lo"], "zip_tdt", "k2:" + ac.M_ZIP_TH, {"lo": "lo"},
     "App 现用：泰语 Zipformer 转写器直接识别老挝语（输出泰文）", ctrl=True)
for nm, base in [("base", "base"), ("medium", "medium")]:
    cand(f"whisper-lo-{nm}", ["lo"], "whisper", f"whisper-hf:alphaedge-ai/whisper-{nm}-lao-16384", {"lo": "lo"},
         f"alphaedge-ai Whisper {nm} 老挝语微调（自定义 16384 词表，本工作流转换 int8，可能转不了）", base=base)


# push 触发时用的参数（workflow_dispatch 可以覆盖）：cands 空 = 全部；pack = 测完后打包上传到 release speech-e2e 的候选
PUSH_DEFAULTS = dict(cands="", pack="", limit=100, budget=60)


def cands_for(lang, keys=None, group=None):
    out = []
    for k, c in C.items():
        if lang not in c["langs"]:
            continue
        if keys and k not in keys:
            continue
        if group and group != k and c["group"][lang] != group:
            continue
        out.append(c)
    return out


# ---------------------------------------------------------------- 文本规范化 / 打分
def norm_text(s, lang):
    s = unicodedata.normalize("NFKC", s or "")
    if lang == "lo" and re.search(r"[\u0e00-\u0e7f]", s):   # 泰文输出按字母对应换写成老挝文再比
        sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "bench"))
        from th2lo import th2lo
        s = th2lo(s)
    if lang == "hi":
        s = s.replace("़", "").replace("ँ", "ं").replace("‌", "").replace("‍", "")
    s = s.lower()
    s = "".join(c if not unicodedata.category(c).startswith(("P", "S")) else " " for c in s)
    return re.sub(r"\s+", " ", s).strip()


# 马来语宽松打分（辅助指标）：两边都去语气词、把常见口语缩写统一成标准写法（malay_conv 的参考转写多写成标准形式，
# 如口里说 tu/tak，参考写 itu/tidak；口语模型照实写出来会被算错）
MS_FILLERS = {"ah", "aa", "ahh", "eh", "ehh", "em", "emm", "er", "erm", "hmm", "hm", "mm", "uh", "um", "uhm", "oh", "ha", "haa"}
MS_CANON = {"tu": "itu", "ni": "ini", "tak": "tidak", "x": "tidak", "dah": "sudah", "nak": "hendak", "kat": "dekat",
            "je": "sahaja", "jer": "sahaja", "aje": "sahaja", "saja": "sahaja", "ye": "ya", "yer": "ya", "la": "lah",
            "tau": "tahu", "ape": "apa", "sape": "siapa", "engkau": "kau", "gak": "juga", "jugak": "juga",
            "sikit": "sedikit", "tetapi": "tapi", "yg": "yang", "dgn": "dengan", "utk": "untuk", "org": "orang",
            "mcm": "macam", "takde": "tidak ada", "xde": "tidak ada", "tiada": "tidak ada", "camni": "macam ini",
            "camtu": "macam itu", "pastu": "lepas itu", "lepastu": "lepas itu"}


def relax_ms(words):
    out = []
    for w in words:
        if w in MS_FILLERS:
            continue
        out += MS_CANON.get(w, w).split()
    return out


def ops(r, h):
    """返回 (删, 插, 替)"""
    try:
        from rapidfuzz.distance import Levenshtein
        d = i = s = 0
        for op in Levenshtein.editops(r, h):
            if op.tag == "delete":
                d += 1
            elif op.tag == "insert":
                i += 1
            else:
                s += 1
        return d, i, s
    except ImportError:
        import e2e_bench
        return e2e_bench.edit_ops(r, h)


_SCRIPTS = [("乌尔都/阿拉伯文", r"[؀-ۿݐ-ݿﭐ-﷿ﹰ-﻿]"),
            ("孟加拉文", r"[ঀ-৿]"), ("古木基文", r"[਀-੿]"), ("古吉拉特文", r"[઀-૿]"),
            ("奥里亚文", r"[଀-୿]"), ("泰米尔文", r"[஀-௿]"), ("泰卢固文", r"[ఀ-౿]"),
            ("卡纳达文", r"[ಀ-೿]"), ("马拉雅拉姆文", r"[ഀ-ൿ]"), ("汉字", r"[一-鿿]")]


def wrong_script(text):
    """印地语识别结果里非天城文/拉丁的文字（按字母数占多数的那种算）"""
    letters = [c for c in text if c.isalpha()]
    if not letters:
        return ""
    for name, pat in _SCRIPTS:
        if len(re.findall(pat, text)) > len(letters) * 0.3:
            return name
    return ""


# ---------------------------------------------------------------- 识别器
def _f(d: Path, pattern, required=True):
    hits = sorted(d.rglob(pattern), key=lambda p: (".int8." not in p.name, len(str(p))))
    if not hits:
        if required:
            raise FileNotFoundError(f"{d.name}/{pattern}")
        return None
    return str(hits[0])


class Rec:
    """统一接口：decode(wav) -> 文本"""

    def __init__(self, c, d: Path, lang, threads=4):
        import sherpa_onnx as so
        self.c, self.lang, self.online = c, lang, False
        k, o = c["kind"], c["opts"]
        tok = _f(d, "*tokens.txt", required=False)
        self.stream_opts = {}
        if k == "omni":
            self.r = so.OfflineRecognizer.from_omnilingual_asr_ctc(model=_f(d, "model*.onnx"), tokens=tok, num_threads=threads)
        elif k == "nemo_ctc":
            self.r = so.OfflineRecognizer.from_nemo_ctc(model=_f(d, "*.onnx"), tokens=tok, num_threads=threads)
        elif k == "zip_ctc":
            self.r = so.OfflineRecognizer.from_zipformer_ctc(model=_f(d, "*.onnx"), tokens=tok, num_threads=threads)
        elif k == "zip_tdt":
            self.r = so.OfflineRecognizer.from_transducer(encoder=_f(d, "encoder*.onnx"), decoder=_f(d, "decoder*.onnx"),
                                                          joiner=_f(d, "joiner*.onnx"), tokens=tok, num_threads=threads)
        elif k == "moonshine":
            self.r = so.OfflineRecognizer.from_moonshine(
                preprocessor=_f(d, "preprocess*.onnx"), encoder=_f(d, "encode*.onnx"),
                uncached_decoder=_f(d, "uncached_decode*.onnx"), cached_decoder=_f(d, "cached_decode*.onnx"),
                tokens=tok, num_threads=threads)
        elif k == "whisper":
            self.r = so.OfflineRecognizer.from_whisper(
                encoder=_f(d, "*encoder*.onnx"), decoder=_f(d, "*decoder*.onnx"), tokens=tok, language=lang,
                task="transcribe", num_threads=threads, tail_paddings=o.get("tail", -1))
            # sherpa 默认每秒最多 6 个词元、最多 224 个：印地语天城文按字节切词元很费，会被截断（以前 Whisper 印地语只出半句）
            self.stream_opts = {"max_tokens_per_second": "30", "max_context_tokens": "-1"} if lang == "hi" else \
                {"max_tokens_per_second": "15"}
        elif k == "online_tdt":
            self.online = True
            self.r = so.OnlineRecognizer.from_transducer(
                tokens=tok, encoder=_f(d, "encoder*.onnx"), decoder=_f(d, "decoder*.onnx"),
                joiner=_f(d, f"joiner-{lang}*.onnx"), num_threads=threads, decoding_method="greedy_search")
        else:
            raise ValueError(k)

    def decode(self, wav):
        if self.online:
            s = self.r.create_stream()
            s.accept_waveform(SR, wav)
            s.accept_waveform(SR, np.zeros(int(0.8 * SR), dtype=np.float32))
            s.input_finished()
            while self.r.is_ready(s):
                self.r.decode_stream(s)
            t = self.r.get_result(s)
            return t if isinstance(t, str) else getattr(t, "text", str(t))
        s = self.r.create_stream()
        for kk, v in self.stream_opts.items():
            s.set_option(kk, v)
        s.accept_waveform(SR, wav)
        self.r.decode_stream(s)
        return s.result.text


def post(text, lang):
    t = re.sub(r"<(hi|ta|te|ur|en|ms|lo|th)>", " ", text or "")
    t = re.sub(r"\s+", " ", t)
    return ac.cleanup(t, lang)


def model_size(d: Path):
    skip = (".md", ".py", ".png", ".jpg", ".txt.bak", ".json", ".gitattributes")
    return sum(p.stat().st_size for p in d.rglob("*") if p.is_file() and not p.name.endswith(skip) and "test_wavs" not in str(p))


# ---------------------------------------------------------------- fetch
def sh(cmd, **kw):
    print("+", cmd, flush=True)
    return subprocess.run(cmd, shell=True, check=True, **kw)


def fetch_k2(name, dst: Path):
    tmp = dst.parent / f".tmp-{dst.name}"
    shutil.rmtree(tmp, ignore_errors=True)
    tmp.mkdir(parents=True)
    sh(f"curl -fsSL --retry 3 '{K2}/{name}.tar.bz2' | tar xj -C '{tmp}'")
    sub = [p for p in tmp.iterdir() if p.is_dir()]
    src = sub[0] if len(sub) == 1 else tmp
    shutil.rmtree(dst, ignore_errors=True)
    shutil.move(str(src), str(dst))
    shutil.rmtree(tmp, ignore_errors=True)
    for t in dst.rglob("test_wavs"):
        shutil.rmtree(t, ignore_errors=True)


def fetch_hf(repo_sub, inc, dst: Path):
    from huggingface_hub import HfApi, hf_hub_download
    parts = repo_sub.split("/")
    repo, sub = "/".join(parts[:2]), "/".join(parts[2:])
    files = HfApi().list_repo_files(repo)
    print(f"  {repo} 共 {len(files)} 个文件；子目录 '{sub}'：", [f for f in files if os.path.dirname(f) == sub][:40], flush=True)
    want = []
    for pat in inc:
        hit = [f for f in files if os.path.dirname(f) == sub and re.search(pat, os.path.basename(f))]
        if not hit and sub:   # 子目录里没有就到根目录找（如 tokens.txt）
            hit = [f for f in files if "/" not in f and re.search(pat, f)]
        if not hit:
            raise FileNotFoundError(f"{repo}/{sub} 里没有 {pat}")
        want += hit
    want += [f for f in files if "/" not in f and re.match(r"(README\.md|LICENSE.*|NOTICE.*)$", f)]
    dst.mkdir(parents=True, exist_ok=True)
    tmp = dst.parent / f".hf-{dst.name}"
    for f in dict.fromkeys(want):
        p = hf_hub_download(repo, f, local_dir=str(tmp))
        shutil.move(p, str(dst / os.path.basename(f)))
    shutil.rmtree(tmp, ignore_errors=True)


def add_script_bias(d: Path, script):
    """Omnilingual 输出层后加一个偏置：不允许的字符 -1e4（等于禁止输出）"""
    import onnx
    from onnx import helper, numpy_helper
    mp = Path(_f(d, "model*.onnx"))
    toks = [l.rsplit(" ", 1) for l in (d / "tokens.txt").read_text("utf-8").splitlines() if l.strip()]
    m = onnx.load(str(mp))
    vocab = int({p.key: p.value for p in m.metadata_props}.get("vocab_size", len(toks)))
    bias = np.full(vocab, -1e4, dtype=np.float32)

    def ok(sym):
        if sym.startswith("<") and sym.endswith(">"):
            return True
        for ch in sym:
            o = ord(ch)
            if ch.isspace() or o < 0x80 or 0x2000 <= o <= 0x206f:
                continue
            if script == "deva" and (0x0900 <= o <= 0x097f or 0xa8e0 <= o <= 0xa8ff):
                continue
            if unicodedata.category(ch)[0] in "PSN" and not ch.isalpha():
                continue
            return False
        return True

    n = 0
    for sym, i in toks:
        if int(i) < vocab and ok(sym):
            bias[int(i)] = 0.0
            n += 1
    g = m.graph
    out = g.output[0].name
    for node in g.node:
        for j, o in enumerate(node.output):
            if o == out:
                node.output[j] = out + "_raw"
    g.initializer.append(numpy_helper.from_array(bias, "script_bias"))
    g.node.append(helper.make_node("Add", [out + "_raw", "script_bias"], [out], name="script_bias_add"))
    onnx.save(m, str(mp))
    print(f"  {d.name}：允许 {n}/{vocab} 个字符", flush=True)


def cmd_fetch(a):
    models = Path(a.models)
    models.mkdir(parents=True, exist_ok=True)
    log = []
    keys = a.cands.split(",") if a.cands else None
    seen = set()
    for c in cands_for(a.lang, keys, a.group):
        k, src = c["opts"].get("dir", c["key"]), c["src"]
        d = models / k
        if k in seen:
            continue
        seen.add(k)
        t0 = time.time()
        if d.exists() and any(d.iterdir()):
            print(f"== {k} 已存在", flush=True)
            continue
        print(f"== 获取 {k}：{src}", flush=True)
        try:
            if src.startswith("k2:"):
                name = src[3:]
                base = models / f"_k2_{name}"
                if not base.exists():
                    fetch_k2(name, base)
                shutil.copytree(base, d)
                if c["opts"].get("bias"):
                    add_script_bias(d, c["opts"]["bias"])
            elif src.startswith("hf:"):
                fetch_hf(src[3:], c["opts"]["inc"], d)
            elif src.startswith("whisper-hf:"):
                import hims_asr_whisper
                hims_asr_whisper.convert(src[len("whisper-hf:"):], c["opts"]["base"], d)
            log.append(dict(cand=k, ok=True, s=round(time.time() - t0), files=sorted(p.name for p in d.rglob("*") if p.is_file())))
        except Exception as e:  # noqa
            import traceback
            traceback.print_exc()
            shutil.rmtree(d, ignore_errors=True)
            log.append(dict(cand=k, ok=False, s=round(time.time() - t0), error=f"{type(e).__name__}: {e}"[:500]))
        sys.stdout.flush()
    for b in models.glob("_k2_*"):
        shutil.rmtree(b, ignore_errors=True)
    with open(a.log, "a", encoding="utf-8") as fo:
        for r in log:
            fo.write(json.dumps(dict(r, lang=a.lang), ensure_ascii=False) + "\n")
    print(json.dumps(log, ensure_ascii=False, indent=1))


# ---------------------------------------------------------------- bench
def cmd_bench(a):
    import e2e_bench as eb
    lang = a.lang
    models = Path(a.models)
    vad = a.vad or str(next(models.rglob("silero_vad.onnx")))
    items = [x for x in eb.load_items(Path(a.data), lang, a.limit) if x["source"] == "real"]
    if a.corpora:
        items = [x for x in items if x["corpus"] in a.corpora.split(",")]
    if a.max_items:
        items = items[:a.max_items]
    t0 = time.time()
    segs = {}
    for it in items:
        try:
            segs[it["id"]] = ac.vad_segments(eb.read_wav(it["wav_path"]), vad)
        except Exception as e:  # noqa
            print(f"  读不了 {it['wav_path']}：{e}", flush=True)
    items = [x for x in items if x["id"] in segs]
    cnt = collections.Counter(x["corpus"] for x in items)
    print(f"== {lang}：{len(items)} 句 {dict(cnt)}，切段用时 {time.time() - t0:.0f}s", flush=True)
    done = collections.defaultdict(set)
    if os.path.exists(a.out):
        for l in open(a.out, encoding="utf-8"):
            r = json.loads(l)
            if r.get("type") == "row":
                done[r["cand"]].add(r["id"])
    fo = open(a.out, "a", encoding="utf-8")
    keys = a.cands.split(",") if a.cands else None
    for c in cands_for(lang, keys, a.group):
        k = c["key"]
        d = models / c["opts"].get("dir", k)
        todo = [x for x in items if x["id"] not in done[k]]
        if not todo:
            print(f"== {k} 已测完", flush=True)
            continue
        meta = dict(type="meta", cand=k, lang=lang, kind=c["kind"], src=c["src"], note=c["note"], ctrl=c["ctrl"])
        if not d.exists():
            meta["error"] = "模型没有下载/转换成功（看 fetch 日志）"
            fo.write(json.dumps(meta, ensure_ascii=False) + "\n")
            fo.flush()
            print(f"== {k} 跳过：{meta['error']}", flush=True)
            continue
        meta["size_mb"] = round(model_size(d) / 1e6, 1)
        t1 = time.time()
        try:
            rec = Rec(c, d, lang, a.threads)
            rec.decode(np.zeros(SR, dtype=np.float32))
        except Exception as e:  # noqa
            meta["error"] = f"sherpa-onnx 2.0.4 加载失败：{type(e).__name__}: {e}"[:600]
            fo.write(json.dumps(meta, ensure_ascii=False) + "\n")
            fo.flush()
            print(f"== {k} {meta['error']}", flush=True)
            continue
        meta["load_s"] = round(time.time() - t1, 2)
        fo.write(json.dumps(meta, ensure_ascii=False) + "\n")
        print(f"== {k}（{meta['size_mb']} MB，加载 {meta['load_s']}s）：{len(todo)} 句", flush=True)
        t_start, asr_s, audio_s, n = time.time(), 0.0, 0.0, 0
        for i, it in enumerate(todo):
            if a.budget_min and time.time() - t_start > a.budget_min * 60:
                print(f"  {k} 超过时间预算 {a.budget_min} 分钟，停在 {i}/{len(todo)}", flush=True)
                fo.write(json.dumps(dict(type="meta", cand=k, lang=lang, truncated=i), ensure_ascii=False) + "\n")
                break
            ss = segs[it["id"]]
            texts, dt = [], 0.0
            for s in ss:
                t2 = time.time()
                try:
                    txt = rec.decode(s)
                except Exception as e:  # noqa
                    txt = ""
                    print(f"  {it['id']} 识别出错：{e}", flush=True)
                dt += time.time() - t2
                texts.append(post(txt, lang))
            hyp = ac.join_recognized(texts, lang) if texts else ""
            seg_s = sum(len(s) for s in ss) / SR
            asr_s += dt
            audio_s += seg_s
            n += 1
            fo.write(json.dumps(dict(type="row", cand=k, lang=lang, id=it["id"], corpus=it["corpus"], style=it.get("style"),
                                     text=it["text"], hyp=hyp, nseg=len(ss), audio_s=round(seg_s, 3), asr_s=round(dt, 4),
                                     dur=it.get("dur")), ensure_ascii=False) + "\n")
            if (i + 1) % 100 == 0:
                fo.flush()
                print(f"  [{i + 1}/{len(todo)}] 实时率 {asr_s / max(audio_s, 1e-9):.3f}，用时 {time.time() - t_start:.0f}s", flush=True)
        fo.flush()
        print(f"== {k} 完成 {n} 句，实时率 {asr_s / max(audio_s, 1e-9):.3f}，用时 {time.time() - t_start:.0f}s", flush=True)
        del rec
    fo.close()


# ---------------------------------------------------------------- report
def score_rows(rows, lang):
    E = collections.Counter()
    by = collections.defaultdict(collections.Counter)
    for r in rows:
        ref, hyp = norm_text(r["text"], lang), norm_text(r["hyp"], lang)
        rw, hw = ref.split(), hyp.split()
        if lang == "lo":   # 老挝语不按空格分词：“WER”一栏也按字算
            rw, hw = list(ref.replace(" ", "")), list(hyp.replace(" ", ""))
        rc, hc = list(ref.replace(" ", "")), list(hyp.replace(" ", ""))
        d, i, s = ops(rw, hw)
        cd, ci, cs = ops(rc, hc)
        ws = wrong_script(r["hyp"]) if lang == "hi" else ""
        if lang == "ms":
            rr, hh = relax_ms(rw), relax_ms(hw)
            xd, xi, xs = ops(rr, hh)
            rx_ref, rx_err = len(rr), xd + xi + xs
        else:
            rx_ref = rx_err = 0
        for key in ("_all", r["corpus"]):
            b = by[key]
            b["n"] += 1
            b["w_ref"] += len(rw)
            b["w_err"] += d + i + s
            b["w_del"] += d
            b["w_ins"] += i
            b["c_ref"] += len(rc)
            b["c_err"] += cd + ci + cs
            b["empty"] += not hyp
            b["x_ref"] += rx_ref
            b["x_err"] += rx_err
            b["audio_s"] += r["audio_s"]
            b["asr_s"] += r["asr_s"]
            if ws:
                b["ws:" + ws] += 1
                b["ws"] += 1
        r["_wer"] = (d + i + s) / max(len(rw), 1)
    return by


def pct(a, b):
    return 100.0 * a / b if b else float("nan")


def cmd_report(a):
    """输入按时间先后排：同一语言+候选只用最后出现它的那个文件里的结果（重跑的候选整组替换）"""
    recs = []
    for fi, f in enumerate(a.inputs):
        for l in open(f, encoding="utf-8"):
            if l.strip():
                r = json.loads(l)
                if "cand" in r and "lang" in r:
                    recs.append((fi, r))
    # 只看识别结果（row/meta）决定用哪个文件；下载日志（fetch-*.jsonl）总排在后面，以前把识别结果整组顶掉了（报告全是“没有结果”）
    latest = {}
    for fi, r in recs:
        if r.get("type") in ("row", "meta"):
            latest[(r["lang"], r["cand"])] = fi
    rows, metas, fetch, kept = [], {}, {}, []
    for fi, r in recs:
        if r.get("type") in ("row", "meta") and latest[(r["lang"], r["cand"])] != fi:
            continue
        kept.append(r)
        if r.get("type") == "row":
            rows.append(r)
        elif r.get("type") == "meta":
            metas.setdefault((r["lang"], r["cand"]), {}).update(r)
        elif "ok" in r:
            fetch[(r["lang"], r["cand"])] = r
    if a.merged_out:
        with open(a.merged_out, "w", encoding="utf-8") as fo:
            for r in kept:
                fo.write(json.dumps({k: v for k, v in r.items() if not k.startswith("_")}, ensure_ascii=False) + "\n")
    uniq = {}
    for r in rows:
        uniq[(r["lang"], r["cand"], r["id"])] = r
    rows = list(uniq.values())
    summary = {}
    md = ["# 印地语 / 马来语离线识别候选实测（sherpa-onnx 2.0.4，App 方式切段）", "",
          f"数据：release speech-e2e 的 real-hi / real-ms 真人录音，每个语料最多 {a.limit} 句（固定种子），干净录音，"
          "Silero 切段（门槛 0.5、停顿 1 秒、往前补 1 秒，同 App）后逐段识别、清理、拼接。",
          "指标：词错误率 WER（字错误率 CER，去空格按字符）；印地语两边都去 nukta、ँ→ं、去 ZWJ/ZWNJ；去标点、小写。"
          "实时率 = 识别耗时 / 切出的录音时长（CI 4 线程 CPU）。大小 = 模型文件合计（int8）。", ""]
    for lang in ("hi", "ms", "lo"):
        lrows = [r for r in rows if r["lang"] == lang]
        cands = [k for (lg, k) in metas if lg == lang] + [k for (lg, k) in fetch if lg == lang]
        cands = list(dict.fromkeys(cands))
        if not cands:
            continue
        corpora = sorted({r["corpus"] for r in lrows}, key=lambda x: (x != "fleurs", x))
        res = {}
        for k in cands:
            rs = [r for r in lrows if r["cand"] == k]
            res[k] = score_rows(rs, lang) if rs else {}
        # 只按所有候选都测完的句子算（被时间预算截断的候选单独标出）
        md += [f"## {LANG_ZH[lang]}（{lang}）", ""]
        head = "| 候选 | 总 WER（CER） | 语料平均 WER | " + " | ".join(corpora) + " | 实时率 | 大小 MB | 句数 |"
        md += [head, "|" + "---|" * (head.count("|") - 1)]
        order = sorted(cands, key=lambda k: pct(res[k]["_all"]["w_err"], res[k]["_all"]["w_ref"]) if res[k] else 1e9)
        summary[lang] = {}
        for k in order:
            m = metas.get((lang, k), {})
            c = C.get(k, {})
            name = f"**{k}**" if c.get("ctrl") else k
            if not res[k]:
                err = m.get("error") or fetch.get((lang, k), {}).get("error") or "没有结果"
                md.append(f"| {name} | 失败：{err[:160]} |" + " |" * (len(corpora) + 4))
                summary[lang][k] = dict(error=err)
                continue
            b = res[k]["_all"]
            wer, cer = pct(b["w_err"], b["w_ref"]), pct(b["c_err"], b["c_ref"])
            per = {cp: (pct(res[k][cp]["w_err"], res[k][cp]["w_ref"]), pct(res[k][cp]["c_err"], res[k][cp]["c_ref"]))
                   for cp in corpora if cp in res[k]}
            macro = sum(v[0] for v in per.values()) / max(len(per), 1)
            rtf = b["asr_s"] / max(b["audio_s"], 1e-9)
            cells = [f"{per[cp][0]:.1f}（{per[cp][1]:.1f}）" if cp in per else "—" for cp in corpora]
            trunc = f"（截断 {m['truncated']}）" if m.get("truncated") is not None else ""
            md.append(f"| {name} | {wer:.1f}（{cer:.1f}） | {macro:.1f} | " + " | ".join(cells) +
                      f" | {rtf:.3f} | {m.get('size_mb', '—')} | {b['n']}{trunc} |")
            summary[lang][k] = dict(wer=round(wer, 2), cer=round(cer, 2), macro_wer=round(macro, 2), rtf=round(rtf, 4),
                                    size_mb=m.get("size_mb"), load_s=m.get("load_s"), n=b["n"],
                                    per_corpus={cp: dict(wer=round(v[0], 2), cer=round(v[1], 2)) for cp, v in per.items()},
                                    relaxed_wer=round(pct(b["x_err"], b["x_ref"]), 2) if lang == "ms" else None,
                                    relaxed_per_corpus={cp: round(pct(res[k][cp]["x_err"], res[k][cp]["x_ref"]), 2)
                                                        for cp in per} if lang == "ms" else None,
                                    empty=b["empty"], del_rate=round(pct(b["w_del"], b["w_ref"]), 2),
                                    ins_rate=round(pct(b["w_ins"], b["w_ref"]), 2),
                                    wrong_script=b["ws"], wrong_script_detail={kk[3:]: v for kk, v in b.items() if kk.startswith("ws:")})
        md += ["", "每格：词错误率（字错误率），%。加粗 = App 现用（对照）。", ""]
        # 细项
        md += ["| 候选 | 删字率 | 插字率 | 空结果 | " + ("错文字" if lang == "hi" else "宽松 WER（总 / 各语料）") +
               " | 加载 s | 说明 |", "|---|---|---|---|---|---|---|"]
        for k in order:
            s = summary[lang][k]
            if "error" in s:
                continue
            wsd = "、".join(f"{kk} {v}" for kk, v in s["wrong_script_detail"].items()) or "0"
            if lang == "ms":
                wsd = f"{s['relaxed_wer']:.1f}（" + "、".join(f"{cp} {v:.1f}" for cp, v in s["relaxed_per_corpus"].items()) + "）"
            md.append(f"| {k} | {s['del_rate']:.1f}% | {s['ins_rate']:.1f}% | {s['empty']} | {wsd} | "
                      f"{s['load_s']} | {C.get(k, {}).get('note', '')} |")
        if lang == "ms":
            md += ["", "宽松 WER：两边都去语气词（ah/eh/em…）、把口语缩写统一成标准写法（tu→itu、tak→tidak、je→sahaja…）后再算，只作参考。"]
        md.append("")
        # 示例：每个语料 2 句，最好的两个候选 + 对照
        ok = [k for k in order if "error" not in summary[lang][k]]
        show = list(dict.fromkeys(ok[:2] + [k for k in ok if C.get(k, {}).get("ctrl")]))
        md += ["<details><summary>示例（每个语料前 2 句）</summary>", ""]
        by_id = {(r["cand"], r["id"]): r for r in lrows}
        for cp in corpora:
            ids = sorted({r["id"] for r in lrows if r["corpus"] == cp})[:2]
            for i in ids:
                ref = next(r["text"] for r in lrows if r["id"] == i)
                md.append(f"- **{cp}** 参考：{ref}")
                for k in show:
                    r = by_id.get((k, i))
                    if r:
                        md.append(f"  - {k}（{100 * r.get('_wer', 0):.0f}%）：{r['hyp']}")
        md += ["", "</details>", ""]
    Path(a.out_md).write_text("\n".join(md) + "\n", encoding="utf-8")
    Path(a.out_json).write_text(json.dumps(summary, ensure_ascii=False, indent=1), encoding="utf-8")
    print("\n".join(md))


# ---------------------------------------------------------------- plan / pack
def cmd_plan(a):
    """输出 matrix（json）；--defaults 时输出 push 默认参数（shell 变量格式）"""
    if a.defaults:
        for k, v in PUSH_DEFAULTS.items():
            print(f"{k}={v}")
        return
    keys = a.cands.split(",") if a.cands else None
    inc = []
    for lang in a.langs.split():
        # 一个候选一个作业（以前同组候选串行，Whisper 在 CPU 上慢，一个作业跑 4 小时以上像卡死）
        inc += [{"lang": lang, "group": c["key"]} for c in cands_for(lang, keys)]
    print(json.dumps({"include": inc}))


def cmd_pack(a):
    models = Path(a.models)
    for k in [x for x in a.cands.split(",") if x]:
        if k in C:
            k = C[k]["opts"].get("dir", k)
        d = models / k
        if not d.exists():
            print(f"没有 {d}，跳过")
            continue
        out = Path(a.out_dir) / f"asr-{k}.tar.bz2"
        sh(f"tar cjf '{out}' -C '{models}' '{k}'")
        print(f"打包 {out} {out.stat().st_size / 1e6:.0f} MB")


def main():
    p = argparse.ArgumentParser()
    sp = p.add_subparsers(dest="cmd", required=True)
    q = sp.add_parser("plan")
    q.add_argument("--langs", default="hi ms")
    q.add_argument("--cands", default="")
    q.add_argument("--defaults", action="store_true")
    q = sp.add_parser("fetch")
    q.add_argument("--lang", required=True)
    q.add_argument("--group", default="")
    q.add_argument("--cands", default="")
    q.add_argument("--models", default="models")
    q.add_argument("--log", default="fetch-log.jsonl")
    q = sp.add_parser("bench")
    q.add_argument("--lang", required=True)
    q.add_argument("--group", default="")
    q.add_argument("--cands", default="")
    q.add_argument("--data", default="data")
    q.add_argument("--models", default="models")
    q.add_argument("--vad", default="")
    q.add_argument("--limit", type=int, default=100)
    q.add_argument("--corpora", default="")
    q.add_argument("--max-items", type=int, default=0)
    q.add_argument("--threads", type=int, default=4)
    q.add_argument("--budget-min", type=float, default=0)
    q.add_argument("--out", required=True)
    q = sp.add_parser("report")
    q.add_argument("--out-md", default="hims-asr-report.md")
    q.add_argument("--out-json", default="hims-asr-summary.json")
    q.add_argument("--limit", type=int, default=100)
    q.add_argument("--merged-out", default="")
    q.add_argument("inputs", nargs="+")
    q = sp.add_parser("pack")
    q.add_argument("--models", default="models")
    q.add_argument("--cands", required=True)
    q.add_argument("--out-dir", default=".")
    a = p.parse_args()
    {"plan": cmd_plan, "fetch": cmd_fetch, "bench": cmd_bench, "report": cmd_report, "pack": cmd_pack}[a.cmd](a)


if __name__ == "__main__":
    main()
