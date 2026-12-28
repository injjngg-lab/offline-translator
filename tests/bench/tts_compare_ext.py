"""tts_compare.py 里不走 sherpa-onnx 的候选：各自的运行库（源码克隆在 <模型目录>/../src，或 pip 装的包）。
这些模型接进 App 要另写文字转音素和推理代码，工作量在报告里单列。

线程数：这些库大多不给线程参数。为了和别的候选同条件，跑的时候在外面用 taskset 限核
（例：taskset -c 0,1 python3 tts_compare.py synth … --threads 2），这里不改它们的内部设置。"""
import sys

import numpy as np


def load(M, name, spec, threads):
    src = M.parent / "src"
    k = spec["kind"]
    if k == "viettiny":
        sys.path[:0] = [str(src / "VietTiny-TTS/data/vi")]
        from say import VietTiny
        t = VietTiny()
        return lambda text, lang: (t.synthesize(text, spec.get("voice", "hai_dang")), 24000)
    if k == "tinyzh":
        sys.path.insert(0, str(src / "tiny-zh-tts"))
        from tiny_zh_tts.infer import TinyZhTTSOnnx
        t = TinyZhTTSOnnx(str(src / "tiny-zh-tts/models"), use_int8=True, threads=threads)
        return lambda text, lang: (t.synth(text)[0], 24000)
    if k == "rangsiman":
        sys.path.insert(0, str(M / "rangsiman-tts"))
        from rangsiman_tts import RangsimanTTS
        t = RangsimanTTS(threads=threads)
        return lambda text, lang: t.synthesize(text, voice=spec.get("voice", "mint"))
    if k == "ptts":
        import ptts
        t = ptts.TTS(spec["model"], lang="en", quant="q8")

        def say(text, lang):
            with t.stream(text, voice=spec.get("voice", "Easton")) as audio:
                return np.concatenate([np.asarray(p, dtype=np.float32).reshape(-1) for p in audio]), audio.sample_rate
        return say
    if k == "nanoedge":
        sys.path.insert(0, str(src / "nano-edge"))
        from onnx_tts import OnnxTTS
        t = OnnxTTS(str(src / "nano-edge"), threads=threads)
        return lambda text, lang: (t(text, voice=spec.get("voice", "af_heart")), 24000)
    if k == "makham":
        import json
        import onnxruntime as ort
        d = M / "makham/paradee_thai"
        vocab = json.load(open(d / "config.json", encoding="utf-8"))["vocab"]
        so = ort.SessionOptions()
        so.intra_op_num_threads = threads
        sess = ort.InferenceSession(str(d / "paradee_thai_int8.onnx"), so, providers=["CPUExecutionProvider"])
        own = spec.get("own", 0)
        if own:
            import thai_g2p
            mine = thai_g2p.ThaiG2p()
            thai_g2p.PLAIN_PUNCT = own == 2
        else:
            from fastthaig2p import G2P, ipa_to_kokoro
            g2p = G2P()

        def say(text, lang):
            ids = mine.ids(text) if own else [0] + [vocab[c] for c in ipa_to_kokoro(g2p.convert(text)) if c in vocab][:508] + [0]
            wav = sess.run(None, {"input_ids": np.array([ids], dtype=np.int64), "speed": np.array([1.0], dtype=np.float32)})[0][0]
            return wav, 24000
        return say
    if k == "piperplus":
        from piper_plus import PiperVoice
        d = M / spec["dir"]
        v = PiperVoice.load(str(next(d.glob("*.onnx"))), config_path=str(d / "config.json"))
        sr = v.config.sample_rate

        def say(text, lang):
            raw = b"".join(v.synthesize_stream_raw(text))
            return np.frombuffer(raw, dtype="<i2").astype(np.float32) / 32768.0, sr
        return say
    if k == "vachana":                                  # 只为同一批句子对照；包每句写文件、可能重复加载，速度栏不作数
        if spec.get("own"):                             # App 的接法：ThaiG2p 换写成 Vachana 的音标，直接跑模型
            import onnxruntime as ort
            import thai_g2p
            mine = thai_g2p.ThaiG2p()
            so = ort.SessionOptions()
            so.intra_op_num_threads = threads
            sess = ort.InferenceSession(str(M / "vachana/voices" / (spec.get("voice", "th_m_1") + ".onnx")), so,
                                        providers=["CPUExecutionProvider"])

            def say(text, lang):
                ids = mine.vachana_ids(text)
                wav = sess.run(None, {"input": np.array([ids], dtype=np.int64),
                                      "input_lengths": np.array([len(ids)], dtype=np.int64),
                                      "scales": np.array([0.667, 1.0, 0.8], dtype=np.float32)})[0].reshape(-1)
                peak = float(np.max(np.abs(wav))) if len(wav) else 0.0
                return (wav / peak if peak > 1e-8 else wav), 22050
            return say
        import os
        import tempfile
        import soundfile as sf
        import vachanatts
        os.makedirs(M / "vachana", exist_ok=True)
        os.chdir(M / "vachana")                         # 这个包把音色下到当前目录的 voices/
        tmp = os.path.join(tempfile.mkdtemp(), "o.wav")

        def say(text, lang):
            vachanatts.TTS(text, voice=spec.get("voice", "th_m_1"), output=tmp)
            wav, sr = sf.read(tmp, dtype="float32")
            return wav, sr
        return say
    raise SystemExit(f"不认识的候选 {name}")
