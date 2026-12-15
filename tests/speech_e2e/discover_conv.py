"""一次性探查（D-006L）：各语言母语真人口语对话录音（带转写）候选能不能下、多大、什么字段。
12-15 用户：测试用语音要地道口语（一对一对话），不要新闻朗读腔。CI 跑（本地拦 huggingface.co）。"""
from pathlib import Path

# 复用 discover.py 里的工具函数（它的模块体会直接跑探查，所以只取“out = [”之前的定义）
_src = (Path(__file__).resolve().parent / "discover.py").read_text("utf-8")
exec(compile(_src[:_src.index("\nout = [")], "discover.py", "exec"))  # noqa: S102

CANDS = [
    "Nexdata/Thai_Conversational_Speech_Data_by_Telephone", "Nexdata/Japanese_Conversational_Speech_by_Mobile_Phone",
    "Nexdata/Japanese_Speech_Data", "CMKL/Porjai-Thai-voice-dataset-korat", "CMKL/Porjai-Thai-voice-dataset-central",
    "hotdogs/thai-speech-20k", "SiangLao/lao-asr-thesis-dataset", "KitTzk/lao_stt_training_data",
    "Phonepadith/laos-speech-dataset", "aidctech/laos-speech-dataset", "HTH-inc/japanese-casual-conversational-speech-golden-dataset-preview",
    "reazon-research/reazonspeech", "japanese-asr/ja_asr.jsut_basic5000", "ai4bharat/IndicVoices", "SPRINGLab/IndicVoices-R_Hindi",
    "malaysia-ai/malay-conversational-speech-corpus", "speechcolab/gigaspeech2", "Nexdata/Hindi_Conversational_Speech_Data_by_Mobile_Phone",
    "Nexdata/Lao_Speech_Data", "Nexdata/Thai_Spontaneous_Speech_Data", "nectec/LOTUSDIS",
]
QUERIES = ["thai conversation", "thai conversational", "thai spontaneous", "isan speech", "isan conversational",
           "lao speech", "lao asr", "laos speech", "japanese conversation", "japanese conversational", "japanese dialogue speech",
           "japanese casual", "hindi conversational", "hindi conversation speech", "chinese conversational speech", "mandarin conversation",
           "english conversational speech", "switchboard", "callhome", "dialogue speech asr"]
out = ["# 母语口语对话录音候选（D-006L）", ""]
for q in QUERIES:
    out.append(f"## 搜索：{q}")
    out += search(q, 25)
    out.append("")
out.append("## 指定候选")
for r in CANDS:
    out.append(repo_info(r))
    cfg = get(f"{DS}/splits?dataset={urllib.parse.quote(r)}")
    for sp in (cfg.get("splits") or [])[:3] if isinstance(cfg, dict) else []:
        out.append("  - " + str(first_rows(r, sp["config"], sp["split"]))[:600])
print("\n".join(out))
