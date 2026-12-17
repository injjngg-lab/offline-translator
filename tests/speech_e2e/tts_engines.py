#!/usr/bin/env python3
"""合成引擎（OmniVoice 以外的几款），给 tts_blind.py（盲比）和 synth.py（SYNTH_ENGINE=…批量合成）共用。

接口和 synth.OmniVoiceEngine 一样：
  eng.name / eng.sr
  eng.weight(text)                    文本“权重”（只用来估时长、算目标语速；没有时长控制的引擎用词数近似）
  eng.prompt(voice, wav_path)         → (提示, 参考片段的“权重/秒”)
  eng.synth(text, lang, voice, wav_path, seed, duration=None, speed=None, style=None) → (float 波形, 采样率)
style：这句台词的说法（见 STYLE_OF_SCENE），能表现语气的引擎据此换参考片段、加非语言标签（笑、叹气、喘、耳语）；
标签只加在送进模型的文字里，回听、评测都和原文比。

成年设定（硬条件）：克隆用的参考音色只用能确认成年的来源——Expresso（Meta 在录音棚请的 4 位职业演员）和
real-en 里 synth.age_unverified() 判为可确认的真人；预置音色（Kokoro / Phonon / Orpheus）不是克隆真人，用成年人声线；
Maya1 用文字描述音色，描述里写明年龄（20 多岁、30 出头）。
"""
import json
import os
import re
import subprocess
import time
import urllib.request

# 台词场景 → 说法。whisper：贴耳低声；breathy：喘、带气息；sigh：事后叹气放松；playful：调情带笑；default：正常说
STYLE_OF_SCENE = {
    "flirt": "playful", "meetup": "playful", "roleplay": "playful",
    "foreplay": "whisper", "dirty": "whisper", "domsub": "whisper",
    "oral": "breathy", "position": "breathy", "climax": "breathy",
    "after": "sigh",
    # D-011 第 6 项新场景：远程（电话/视频/文爱）贴着话筒小声说；约炮协商、开房带笑；确认意愿时轻声。
    # 叫停（stop）、吵架和好（makeup）、安全/付费/情趣用品照常说（default）
    "remote": "whisper", "consent": "whisper", "hookup": "playful", "hotel": "playful",
}


def line_style(row):
    """台词行 → 说法。只给亲密类台词加语气，普通对照台词一律 default（不然“像不像床上”就成了泄题）。"""
    cat = (row.get("cat") or row.get("style") or "").lower()
    if "intim" not in cat and "adult" not in cat:
        return "default"
    return STYLE_OF_SCENE.get(row.get("scene") or "", "default")


# 各引擎的非语言标签写法（放在句首；None 表示这种说法不加标签）
TAGS = {
    "chatterbox": {"playful": "[chuckle]", "sigh": "[sigh]", "breathy": "[gasp]"},
    "omnivoice": {"playful": "[laughter]", "sigh": "[sigh]"},
    "maya1": {"playful": "<giggle>", "sigh": "<sigh>", "breathy": "<exhale>", "whisper": "<whisper>"},
    "orpheus": {"playful": "<chuckle>", "sigh": "<sigh>", "breathy": "<gasp>"},
}
# Expresso 的朗读风格里挑哪种当参考片段
EXPRESSO_REF = {"default": "default", "whisper": "whisper", "breathy": "whisper", "sigh": "default",
                "playful": "laughing"}


def tagged(text, engine, style):
    t = (TAGS.get(engine) or {}).get(style)
    return f"{t} {text}" if t else text


def words(text):
    return len(re.findall(r"[A-Za-z0-9']+", text or ""))


def _np_audio(x):
    import numpy as np
    if hasattr(x, "detach"):
        x = x.detach().cpu().float().numpy()
    return np.asarray(x, dtype=np.float32).reshape(-1)


def wsola(x, rate, sr, win_ms=25.0, tol_ms=8.0):
    """保持音高的变速（WSOLA，波形相似叠加）：rate > 1 说得更快。只用 numpy。
    给没有时长控制的引擎做“偏快”一档：真人说快了音高不变、每个音都短一点，直接重采样会变尖。"""
    import numpy as np
    x = np.asarray(x, dtype=np.float32).reshape(-1)
    if abs(rate - 1.0) < 0.02 or len(x) < sr // 5:
        return x
    n = int(sr * win_ms / 1000) // 2 * 2
    hop, tol = n // 2, int(sr * tol_ms / 1000)
    win = np.hanning(n + 1)[:n].astype(np.float32)   # 周期汉宁窗：半窗步长叠加恒为 1
    off = tol + n
    xp = np.concatenate([np.zeros(off, np.float32), x, np.zeros(tol + 2 * n, np.float32)])
    n_out = int(len(x) / rate)
    out = np.zeros(n_out + 2 * n, np.float32)
    out[:n] += xp[off:off + n] * win
    prev, k = off, 1
    while k * hop + n <= len(out):
        lo = off + int(round(k * hop * rate)) - tol
        if lo + 2 * tol + n > len(xp) or prev + hop + n > len(xp):
            break
        want = xp[prev + hop: prev + hop + n]          # 上一帧自然接下去的样子
        corr = np.correlate(xp[lo: lo + 2 * tol + n], want, mode="valid")
        best = lo + int(np.argmax(corr))
        out[k * hop: k * hop + n] += xp[best: best + n] * win
        prev, k = best, k + 1
    return out[:n_out]


class _WordWeight:
    """没有时长控制的引擎：权重 = 词数（synth.py 用来估预期时长、判时长异常）。"""

    def weight(self, text):
        return float(max(words(text), 1))

    def prompt(self, voice, wav_path):
        return None, 2.5


# ---------------------------------------------------------------- OmniVoice（换 Expresso 风格参考 + 标签）
def omni_expresso_engine(steps):
    import synth   # noqa: E402  只在 CI 里用到（要 torch / omnivoice）

    class OmniExpresso(synth.OmniVoiceEngine):
        """同一个 OmniVoice，参考片段按这句的说法换成同一位演员的耳语/笑着说/正常说，句首加 [laughter]/[sigh]。"""
        styled = True

        def __init__(self, steps):
            super().__init__(steps)
            self.name = synth.MODEL_ID + "+expresso"

        def synth(self, text, lang, voice, wav_path, seed, duration=None, speed=None, fast=None, style=None):
            v, wp = _styled_ref(voice, wav_path, style)
            return super().synth(tagged(text, "omnivoice", style), lang, v, wp, seed, duration=duration,
                                 speed=speed, fast=fast)

    return OmniExpresso(steps)


def _styled_ref(voice, wav_path, style):
    """voice 有 styles（Expresso）时，按说法换参考片段；返回 (音色 dict, 参考 wav 路径)。"""
    st = (voice.get("styles") or {}).get(EXPRESSO_REF.get(style or "default", "default"))
    if not st:
        return voice, wav_path
    # voices.jsonl 里 wav 是相对 {real}/{lang}/ 的路径；wav_path = 那个目录 + voice["wav"]
    root = wav_path[: len(wav_path) - len(voice["wav"])] if wav_path and wav_path.endswith(voice["wav"]) else \
        os.path.dirname(wav_path or "")
    return dict(voice, id=f"{voice['id']}-{EXPRESSO_REF.get(style, 'default')}", text=st["text"],
                wav=st["wav"]), os.path.join(root, st["wav"])


# ---------------------------------------------------------------- Chatterbox Turbo（Resemble AI，MIT，350M）
class ChatterboxTurboEngine(_WordWeight):
    styled = True
    tempo_post = True   # 没有时长控制：f / vf 档合成后变速（synth.style_kw 传 tempo）

    def __init__(self, steps=None):
        import torch
        torch.set_num_threads(os.cpu_count() or 4)
        from chatterbox.tts_turbo import ChatterboxTurboTTS
        t0 = time.time()
        try:
            self.model = ChatterboxTurboTTS.from_pretrained(device="cpu")
        except Exception as e:  # noqa  有的版本 from_pretrained 要求登录 HF：自己下到本地再加载
            print(f"  from_pretrained 失败（{type(e).__name__}: {str(e)[:120]}），改 snapshot_download + from_local",
                  flush=True)
            from huggingface_hub import snapshot_download
            p = snapshot_download("ResembleAI/chatterbox-turbo", token=False)
            self.model = ChatterboxTurboTTS.from_local(p, "cpu")
        self.torch = torch
        self.sr = int(self.model.sr)
        self.name = "ResembleAI/chatterbox-turbo"
        print(f"  Chatterbox Turbo 加载 {time.time() - t0:.0f}s，采样率 {self.sr}", flush=True)

    def synth(self, text, lang, voice, wav_path, seed, duration=None, speed=None, style=None, tempo=None, **_):
        _, wp = _styled_ref(voice, wav_path, style)
        self.torch.manual_seed(seed)
        with self.torch.inference_mode():
            wav = self.model.generate(tagged(text, "chatterbox", style), audio_prompt_path=wp)
        wav = _np_audio(wav)
        if tempo and tempo != 1.0:
            wav = wsola(wav, tempo, self.sr)
        return wav, self.sr


# ---------------------------------------------------------------- Chatterbox Multilingual（Resemble AI，MIT，500M，23 种语言）
class ChatterboxMTLEngine:
    """D-011 第 6 项：多语言版 Chatterbox（含中/日/韩/印地/马来，不含越/泰/老挝），能克隆参考片段的音色和说法。
    没有时长控制（f 档合成后变速），不认 [laugh] 这类标签（只靠换参考片段带语气）。
    参考片段和目标语言不同（比如英语演员念韩语）时按官方说明把 cfg_weight 设 0，减轻带口音。"""
    styled = True
    tempo_post = True
    LANGS = {"zh", "ja", "ko", "hi", "en", "ms"}

    def __init__(self, steps=None):
        import torch
        torch.set_num_threads(os.cpu_count() or 4)
        from chatterbox.mtl_tts import ChatterboxMultilingualTTS
        t0 = time.time()
        orig = torch.load

        def cpu_load(*a, **kw):   # 有的版本权重存的是 GPU 张量，CPU 机器上要指明 map_location
            kw.setdefault("map_location", "cpu")
            return orig(*a, **kw)

        torch.load = cpu_load
        try:
            try:
                self.model, ver = ChatterboxMultilingualTTS.from_pretrained(device="cpu", t3_model="v3"), "v3"
            except TypeError:
                self.model, ver = ChatterboxMultilingualTTS.from_pretrained(device="cpu"), "default"
        finally:
            torch.load = orig
        self.torch = torch
        self.sr = int(self.model.sr)
        self.name = f"ResembleAI/chatterbox-multilingual:{ver}"
        print(f"  Chatterbox Multilingual（{ver}）加载 {time.time() - t0:.0f}s，采样率 {self.sr}", flush=True)

    def weight(self, text):
        cjk = sum(1 for c in text or "" if ord(c) > 0x2E80)
        return float(max(cjk or len((text or "").split()), 1))

    def prompt(self, voice, wav_path):
        return None, 2.5

    def synth(self, text, lang, voice, wav_path, seed, duration=None, speed=None, style=None, tempo=None, **_):
        if lang not in self.LANGS:
            raise RuntimeError(f"Chatterbox Multilingual 不支持 {lang}")
        v, wp = _styled_ref(voice, wav_path, style)
        cross = (v.get("lang") or ("en" if v.get("corpus") == "expresso" else lang)) != lang
        self.torch.manual_seed(seed)
        with self.torch.inference_mode():
            wav = self.model.generate(text, language_id=lang, audio_prompt_path=wp,
                                      cfg_weight=0.0 if cross else 0.5)
        wav = _np_audio(wav)
        if tempo and tempo != 1.0:
            wav = wsola(wav, tempo, self.sr)
        return wav, self.sr


# ---------------------------------------------------------------- Kokoro 82M（Apache-2.0，预置音色）
class KokoroEngine(_WordWeight):
    def __init__(self, steps=None):
        import torch
        torch.set_num_threads(os.cpu_count() or 4)
        from kokoro import KPipeline
        self.pipe = KPipeline(lang_code="a", repo_id="hexgrad/Kokoro-82M")
        self.sr, self.name = 24000, "hexgrad/Kokoro-82M"
        self.speed = float(os.environ.get("KOKORO_SPEED", "1.15"))   # 默认语速偏慢，口语偏快一点

    def synth(self, text, lang, voice, wav_path, seed, duration=None, speed=None, style=None, **_):
        import numpy as np
        parts = []
        for res in self.pipe(text, voice=voice["id"], speed=self.speed * (speed or 1.0)):
            a = res.audio if hasattr(res, "audio") else res[2]
            if a is not None:
                parts.append(_np_audio(a))
        return (np.concatenate(parts) if parts else np.zeros(1600, np.float32)), self.sr


# ---------------------------------------------------------------- Phonon 31M（Gradium，Apache-2.0，预置音色）
class PhononEngine(_WordWeight):
    def __init__(self, steps=None):
        import ptts
        self.tts = ptts.TTS("hf://gradium/phonon-31m-en", lang="en", quant=os.environ.get("PHONON_QUANT", "q8"))
        self.sr, self.name = 24000, "gradium/phonon-31m-en"

    def synth(self, text, lang, voice, wav_path, seed, duration=None, speed=None, style=None, **_):
        import tempfile
        import soundfile as sf
        with tempfile.TemporaryDirectory() as d:
            p = os.path.join(d, "o.wav")
            self.tts.save(p, text, voice=voice["id"])
            x, sr = sf.read(p, dtype="float32", always_2d=True)
        self.sr = sr
        return x.mean(axis=1), sr


# ---------------------------------------------------------------- Maya1 / Orpheus（3B Llama + SNAC，GGUF 用 llama-server 在 CPU 上跑）
SOH, BOS, EOT, EOH, SOA, SOS, EOS = 128259, 128000, 128009, 128260, 128261, 128257, 128258
CODE0 = 128266


class LlamaSnacEngine(_WordWeight):
    """kind = maya1（文字描述音色，Apache-2.0）或 orpheus（预置音色 tara/leo…，Llama 3.2 许可）。
    环境变量 TTS_GGUF = gguf 路径，LLAMA_SERVER = llama-server 可执行文件。"""
    styled = True

    def __init__(self, kind, steps=None):
        import torch
        from snac import SNAC
        torch.set_num_threads(os.cpu_count() or 4)
        self.kind, self.torch = kind, torch
        self.snac = SNAC.from_pretrained("hubertsiuzdak/snac_24khz").eval()
        self.sr = 24000
        self.name = f"{kind}-gguf:{os.path.basename(os.environ['TTS_GGUF'])}"
        self.port = int(os.environ.get("LLAMA_PORT", "8091"))
        cmd = [os.environ.get("LLAMA_SERVER", "llama-server"), "-m", os.environ["TTS_GGUF"], "--port", str(self.port),
               "-c", "4096", "-t", str(os.cpu_count() or 4), "-np", "1"]
        self.log = open("llama-server.log", "w")
        self.proc = subprocess.Popen(cmd, stdout=self.log, stderr=subprocess.STDOUT)
        t0 = time.time()
        while True:
            try:
                with urllib.request.urlopen(f"http://127.0.0.1:{self.port}/health", timeout=5) as r:
                    if r.status == 200:
                        break
            except Exception:  # noqa
                pass
            if self.proc.poll() is not None or time.time() - t0 > 600:
                raise RuntimeError("llama-server 没起来，见 llama-server.log")
            time.sleep(2)
        print(f"  llama-server 就绪 {time.time() - t0:.0f}s（{self.name}）", flush=True)

    def _post(self, path, body, stream=False):
        req = urllib.request.Request(f"http://127.0.0.1:{self.port}{path}", data=json.dumps(body).encode(),
                                     headers={"Content-Type": "application/json"})
        return urllib.request.urlopen(req, timeout=1800)

    def _tok(self, text):
        with self._post("/tokenize", {"content": text, "add_special": False}) as r:
            return json.load(r)["tokens"]

    def prompt_ids(self, text, voice, style):
        if self.kind == "maya1":
            body = f'<description="{voice["desc"]}"> {tagged(text, "maya1", style)}'
            return [SOH, BOS] + self._tok(body) + [EOT, EOH, SOA, SOS]
        return [SOH, BOS] + self._tok(f'{voice["id"]}: {tagged(text, "orpheus", style)}') + [EOT, EOH]

    def synth(self, text, lang, voice, wav_path, seed, duration=None, speed=None, style=None, **_):
        import numpy as np
        ids = self.prompt_ids(text, voice, style)
        est = (duration or (words(text) / 2.6 + 1.5))
        n_pred = int(min(2400, max(250, est * 84 * 1.8)))
        body = {"prompt": ids, "n_predict": n_pred, "temperature": 0.4 if self.kind == "maya1" else 0.6,
                "top_p": 0.9, "top_k": 0, "min_p": 0.0, "repeat_penalty": 1.1, "repeat_last_n": 64,
                "seed": int(seed), "stream": True, "return_tokens": True, "cache_prompt": False}
        toks = []
        with self._post("/completion", body) as r:
            for line in r:
                line = line.decode("utf-8", "ignore").strip()
                if not line.startswith("data:"):
                    continue
                try:
                    d = json.loads(line[5:].strip())
                except ValueError:
                    continue
                toks.extend(d.get("tokens") or [])
                if EOS in toks or d.get("stop"):
                    break
        if EOS in toks:
            toks = toks[:toks.index(EOS)]
        if SOS in toks:
            toks = toks[len(toks) - toks[::-1].index(SOS):]
        codes = [t - CODE0 for t in toks if CODE0 <= t < CODE0 + 7 * 4096]
        n = len(codes) // 7
        if n < 3:
            raise RuntimeError(f"没生成出音频（{len(toks)} 个词元）")
        l1, l2, l3 = [], [], []
        for i in range(n):
            s = codes[7 * i: 7 * i + 7]
            l1.append(s[0] % 4096)
            l2 += [s[1] % 4096, s[4] % 4096]
            l3 += [s[2] % 4096, s[3] % 4096, s[5] % 4096, s[6] % 4096]
        T = self.torch
        with T.inference_mode():
            z = self.snac.quantizer.from_codes([T.tensor([l1]), T.tensor([l2]), T.tensor([l3])])
            a = self.snac.decoder(z).reshape(-1).numpy()
        if self.kind == "maya1":
            a = a[2048:]
        return np.asarray(a, np.float32), self.sr

    def close(self):
        try:
            self.proc.terminate()
        except Exception:  # noqa
            pass


ENGINES = ["omni-real", "omni-expresso", "chatterbox", "chatterbox-mtl", "kokoro", "phonon", "maya1", "orpheus"]


def make(kind, steps=16):
    if kind in ("omni-real", "omnivoice"):
        import synth
        return synth.OmniVoiceEngine(steps)
    if kind == "omni-expresso":
        return omni_expresso_engine(steps)
    if kind == "chatterbox":
        return ChatterboxTurboEngine()
    if kind == "chatterbox-mtl":
        return ChatterboxMTLEngine()
    if kind == "kokoro":
        return KokoroEngine()
    if kind == "phonon":
        return PhononEngine()
    if kind in ("maya1", "orpheus"):
        return LlamaSnacEngine(kind)
    raise RuntimeError(f"未知引擎 {kind}")


# 预置音色 / 文字描述音色（不克隆真人）。性别按引擎文档；Phonon 的音色名在 CI 里从 gradium/phonon-voices 列出来
PRESET_VOICES = {
    "kokoro": [("af_heart", "female"), ("af_bella", "female"), ("am_michael", "male"), ("am_fenrir", "male")],
    "orpheus": [("tara", "female"), ("leah", "female"), ("leo", "male"), ("dan", "male")],
    "maya1": [
        ("maya-f", "female", "Realistic female voice in her late 20s with an American accent. Soft, warm and intimate, "
                             "slightly breathy, close to the microphone, natural fast conversational pacing."),
        ("maya-m", "male", "Realistic male voice in his early 30s with an American accent. Low, warm and relaxed, "
                           "close to the microphone, natural fast conversational pacing."),
    ],
}


def preset_voices(kind):
    if kind == "phonon":
        names = [x.strip() for x in os.environ.get("PHONON_VOICES", "").split(",") if x.strip()]
        if not names:
            try:
                from huggingface_hub import list_repo_files
                fs = list_repo_files("gradium/phonon-voices")
                names = sorted({os.path.splitext(os.path.basename(f))[0] for f in fs
                                if f.endswith((".safetensors", ".pt", ".bin", ".npy", ".wav"))})[:6]
            except Exception as e:  # noqa
                print(f"  列 Phonon 音色失败：{e}", flush=True)
        names = names or ["Easton"]
        return [{"id": n, "gender": "unknown", "corpus": "phonon-preset", "text": ""} for n in names]
    out = []
    for v in PRESET_VOICES.get(kind, []):
        d = {"id": v[0], "gender": v[1], "corpus": f"{kind}-preset", "text": ""}
        if len(v) > 2:
            d["desc"] = v[2]
        out.append(d)
    return out
