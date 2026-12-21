"""一次性探查（D-016 长段线，12-21）：英语/中文 1–3 分钟连续说话的真人录音候选（长对话、演讲、说明讲解、广播），
看能不能下、多大、字段、有没有人工译文。CI 跑（本地拦 huggingface.co）：longform-discover.yml。
用户 12-21：“长对话通常是普通场景，广播，说明，演讲等等”“重点场景是英文和中文”。"""
from pathlib import Path

_src = (Path(__file__).resolve().parent / "discover.py").read_text("utf-8")
exec(compile(_src[:_src.index("\nout = [")], "discover.py", "exec"))  # noqa: S102

CANDS = [
    # 长段、带时间戳的通用来源
    "espnet/yodas2", "espnet/yodas", "distil-whisper/tedlium-long-form", "LIUM/tedlium", "distil-whisper/tedlium",
    "facebook/voxpopuli", "MLCommons/peoples_speech", "speechcolab/gigaspeech", "fixie-ai/gigaspeech",
    # 带人工中文/英文译文的长段语音翻译
    "BSTC/BSTC", "ymoslem/acl-6060", "IWSLT/acl6060", "msclar/acl-6060", "FBK-MT/acl-6060", "skoneru/acl6060",
    "asahi417/seamless-align-enA-zhA", "TwinkStart/GigaST", "SpeechColab/GigaST", "ky552/cszs_zh_en",
    "AudioLLMs/covost2_zh_en_test_v1", "Punchwe/ted_talk_multi_parallel",
    # 中文长段
    "TwinkStart/AISHELL-4", "AISHELL/AISHELL-4", "Jzuluaga/aishell4", "TwinkStart/WenetSpeech", "wenet-e2e/wenetspeech",
    "MagicData/RAMC", "EaseZh/MagicData-RAMC", "BAAI/CS-Dialogue", "TwinkStart/KeSpeech",
    "amphion/Emilia-Dataset", "Amphion/Emilia-YODAS",
    # 广播/播报
    "Shubhamk/scotrail-announcements", "jmisilo/scotrail", "speechbrain/scotrail",
]
QUERIES = ["acl 6060", "acl6060", "bstc", "simultaneous translation", "long-form speech", "longform", "tedlium", "ted talk speech",
           "lecture speech", "podcast", "audiobook chinese", "chinese podcast", "chinese lecture", "mandarin podcast", "chinese news speech",
           "mandarin speech long", "aishell-4", "aishell4", "meeting mandarin", "announcement speech", "station announcement",
           "airport announcement", "train announcement", "public address", "broadcast news speech", "news broadcast mandarin",
           "yodas", "emilia", "speech translation zh en", "speech translation en zh", "gigast", "must-c", "voxpopuli",
           "tour guide speech", "presentation speech", "sermon speech", "vlog speech"]
out = ["# 长段真人录音候选（D-016，英/中）", ""]
for q in QUERIES:
    out.append(f"## 搜索：{q}")
    out += search(q, 25)
    out.append("")
out.append("## 指定候选")
for r in CANDS:
    out.append(repo_info(r))
    cfg = get(f"{DS}/splits?dataset={urllib.parse.quote(r)}")
    sps = (cfg.get("splits") or []) if isinstance(cfg, dict) else []
    for sp in [s for s in sps if s["config"] in ("en000", "zh000", "en100", "zh100", "en", "zh")][:4] or sps[:3]:
        out.append("  - " + str(first_rows(r, sp["config"], sp["split"]))[:600])
print("\n".join(out))
