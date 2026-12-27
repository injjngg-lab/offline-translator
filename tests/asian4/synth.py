"""把 tests/asian4/scripts/*.jsonl 的每句台词合成为 16 kHz 单声道 wav（两档语速），供识别评测用。

用 edge-tts（微软在线神经网络语音，只在 CI 里跑）；A/B 两个说话人用不同性别的声音。
输出：OUT/{lang}/{id}@{rate}.wav，rate 为 n（正常）或 f（快 25%）。已存在的文件跳过。
用法：python3 synth.py 脚本目录 输出目录 [语言,...]
"""
import asyncio
import json
import os
import subprocess
import sys
from pathlib import Path

import edge_tts

SCRIPTS, OUT = Path(sys.argv[1]), Path(sys.argv[2])
LANGS = (sys.argv[3] if len(sys.argv) > 3 else "ja,ko,th,vi").split(",")
VOICES = {
    "ja": ("ja-JP-KeitaNeural", "ja-JP-NanamiNeural"),
    "ko": ("ko-KR-InJoonNeural", "ko-KR-SunHiNeural"),
    "th": ("th-TH-NiwatNeural", "th-TH-PremwadeeNeural"),
    "vi": ("vi-VN-NamMinhNeural", "vi-VN-HoaiMyNeural"),
}
RATES = {"n": "+0%", "f": "+25%"}


async def one(text, voice, rate, wav: Path, sem):
    if wav.exists() and wav.stat().st_size > 2000:
        return True
    async with sem:
        mp3 = wav.with_suffix(".mp3")
        for attempt in range(4):
            try:
                await edge_tts.Communicate(text, voice, rate=rate).save(str(mp3))
                subprocess.run(["ffmpeg", "-loglevel", "error", "-y", "-i", str(mp3), "-ac", "1", "-ar", "16000", str(wav)],
                               check=True)
                mp3.unlink()
                return True
            except Exception as e:  # 网络偶发错误重试
                print(f"  重试 {wav.name}: {e}", flush=True)
                await asyncio.sleep(2 + attempt * 3)
        return False


async def main():
    sem = asyncio.Semaphore(int(os.environ.get("TTS_PAR", "6")))
    for lang in LANGS:
        rows = [json.loads(l) for l in (SCRIPTS / f"{lang}.jsonl").read_text("utf-8").splitlines() if l.strip()]
        d = OUT / lang
        d.mkdir(parents=True, exist_ok=True)
        jobs = []
        for r in rows:
            voice = VOICES[lang][0 if r["spk"] == "A" else 1]
            for k, rate in RATES.items():
                jobs.append(one(r["text"], voice, rate, d / f"{r['id']}@{k}.wav", sem))
        ok = await asyncio.gather(*jobs)
        print(f"{lang}: {sum(ok)}/{len(ok)} 条合成成功", flush=True)


asyncio.run(main())
