"""整条流程测试：对方说话（用朗读模型合成录音）→ 断句 → 识别 → 离线翻译 → 朗读译文，统计每一步耗时。
中文、泰语在 App 里用手机系统朗读：中文原话改用 SenseVoice 自带录音，译文为中文/泰语时不做朗读。

用法：python3 e2e_test.py 模型目录 mt_cli路径 模型.gguf 线程数 [报告.md]
"""
import json
import subprocess
import sys
import time
from pathlib import Path

import numpy as np

sys.argv, extra = sys.argv[:2], sys.argv[2:]
CLI, GGUF, THREADS = extra[0], extra[1], extra[2]
REPORT = Path(extra[3]) if len(extra) > 3 else None
sys.argv.append("/dev/null")
# 复用 speech_test 里加载好的模型和工具函数（不重复跑它的测试结果）
import importlib.util  # noqa: E402

spec = importlib.util.spec_from_file_location("st", Path(__file__).with_name("speech_test.py"))
st = importlib.util.module_from_spec(spec)
try:
    spec.loader.exec_module(st)
except SystemExit:
    pass
sys.path.insert(0, str(Path(__file__).parent))
from mt_test import build_prompt  # noqa: E402  pylint: disable=wrong-import-position

CASES = [("en", "zh", "Excuse me, could you tell me where the train station is? I am a little lost."),
         ("zh", "en", "火车站往前走两个路口，然后右转就到了。"),
         ("ja", "zh", "すみません、このバスは空港に行きますか。"),
         ("zh", "vi", "我想订一张明天去河内的车票。"),
         ("vi", "zh", "Bạn có thể nói chậm hơn một chút được không?")]
REC = {"zh": st.sense, "en": st.sense, "ja": st.asr_ja, "vi": st.asr_vi}

mt = subprocess.Popen([CLI, GGUF, THREADS], stdin=subprocess.PIPE, stdout=subprocess.PIPE, text=True)
json.loads(mt.stdout.readline())  # 加载完成
rows = []
SYSTEM_TTS = {"th"} | ({"zh"} if st.tts_zh is None else set())
for src, tgt, text in CASES:
    if src in SYSTEM_TTS:
        # 没有该语言的离线朗读，无法合成原话：用识别模型自带的测试录音代替
        text = "（SenseVoice 自带录音 zh.wav）"
        speech = st.trim(st.load_wav16k(st.find("sherpa-onnx-sense-voice*/test_wavs/zh.wav")))
    else:
        wav, sr, _ = st.speak(src, text)
        speech = st.trim(st.resample(wav, sr))
    audio = np.concatenate([np.zeros(8000, np.float32), speech, np.zeros(int(16000 * 1.2), np.float32)])
    t0 = time.time()
    segs = st.vad_segments(audio, 0.7)
    t_vad = time.time()
    heard, _ = st.recognize(REC[src], np.concatenate(segs))
    t_asr = time.time()
    mt.stdin.write(build_prompt(heard, src, tgt).replace("\n", "\\n") + "\n")
    mt.stdin.flush()
    r = json.loads(mt.stdout.readline())
    t_mt = time.time()
    system_voice = tgt in SYSTEM_TTS
    out_wav, out_sr, tts_s = (np.zeros(1), 16000, 0.0) if system_voice else st.speak(tgt, r["out"])
    rows.append(dict(src=src, tgt=tgt, said=text, heard=heard, translated=r["out"], segments=len(segs),
                     asr_s=round(t_asr - t_vad, 2), mt_s=round(t_mt - t_asr, 2), mt_first_s=round(r["first_ms"] / 1000, 2),
                     tts_s=round(tts_s, 2), total_s=round(t_asr - t_vad + (t_mt - t_asr) + tts_s, 2),
                     ok=len(segs) == 1 and bool(r["out"].strip()) and (system_voice or len(out_wav) > 1000)))
# 印地语被识别成乌尔都文时，App 用翻译模型改写成天城文（OfflineTranslator.urduToHindi，提示词须一致）
for urdu in ["ماف کیجیے سب سے نزدی کی میٹرو اسٹیشن کا ہے", "یہ کتنے کا ہے کیا تھوڑا سستا کر سکتے ہیں"]:
    mt.stdin.write(("Translate the following segment into Hindi, without additional explanation.\n\n" + urdu).replace("\n", "\\n") + "\n")
    mt.stdin.flush()
    r = json.loads(mt.stdout.readline())
    out = r["out"].strip()
    deva = sum("\u0900" <= c <= "\u097f" for c in out)
    letters = sum(c.isalpha() for c in out) or 1
    rows.append(dict(src="ur", tgt="hi", said=urdu, heard=urdu, translated=out, segments=1, asr_s=0, mt_s=round(r["total_ms"] / 1000, 2),
                     mt_first_s=round(r["first_ms"] / 1000, 2), tts_s=0, total_s=round(r["total_ms"] / 1000, 2),
                     ok=deva > letters * 0.6))
mt.stdin.close()
mt.wait()
print(json.dumps(rows, ensure_ascii=False, indent=1))
if REPORT:
    md = ["## 整条流程测试（说完一句 → 开始朗读译文）", "",
          "不含“等停顿判断说完”的 0.7 秒。耗时为 CI 电脑数据，手机需实测。", "",
          "| 方向 | 说的话 | 识别结果 | 译文 | 识别(秒) | 翻译(秒) | 朗读生成(秒) | 合计(秒) | 结果 |",
          "| --- | --- | --- | --- | --- | --- | --- | --- | --- |"]
    for r in rows:
        md.append(f"| {r['src']}→{r['tgt']} | {r['said']} | {r['heard']} | {r['translated']} | {r['asr_s']} | {r['mt_s']} | "
                  f"{r['tts_s']} | {r['total_s']} | {'通过' if r['ok'] else '失败'} |")
    REPORT.write_text("\n".join(md) + "\n", encoding="utf-8")
sys.exit(0 if all(r["ok"] for r in rows) else 1)
