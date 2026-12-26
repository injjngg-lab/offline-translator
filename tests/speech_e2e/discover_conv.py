"""一次性探查（D-006L）：各语言母语真人口语对话录音（带转写）候选能不能下、多大、什么字段。
12-15 用户：测试用语音要地道口语（一对一对话），不要新闻朗读腔。CI 跑（本地拦 huggingface.co）。"""
from pathlib import Path

# 复用 discover.py 里的工具函数（它的模块体会直接跑探查，所以只取“out = [”之前的定义）
_src = (Path(__file__).resolve().parent / "discover.py").read_text("utf-8")
exec(compile(_src[:_src.index("\nout = [")], "discover.py", "exec"))  # noqa: S102

CANDS = [  # 第二轮（17:05）：第一轮搜到的口语对话候选，看字段、文件格式、大小
    "SpeechDataAI/thai-conversational-speech", "Nexdata-AI/211-Hours-Thai-Full-Duplex-Spontaneous-Dialogue-Smartphone-speech-Data-Sample",
    "Chakron2006/ThaiConversation-V.1", "SpeechDataAI/japanese-conversational-speech",
    "Nexdata-AI/500-Hours-Japanese-48khz-Full-Duplex-Spontaneous-Dialogue-Smartphone-speech-Data-Sample",
    "MagicHub/Japanese_Spontaneous_Conversation_Training_Dataset", "MagicDataTech/Japanese_Spontaneous_Conversation_Training_Dataset",
    "DataoceanAI/Dolphin_Model_Japanese-Conversational-Speech-Recognition-Corpus", "AIxBlock/Human-to-machine-Japanese-audio-call-center-conversations",
    "ayousanz/callhome-ja-plus", "SpeechDataAI/hindi-conversational-speech", "equal-ai/conversational_hindi", "equal-ai/conversational-hindi-large",
    "DataoceanAI/Dolphin_Model_Hindi-Conversational-Speech-Recognition-Corpus", "SpeechDataAI/us-english-conversational-speech",
    "SpeechDataAI/singapore-english-conversational-speech", "model-dataset/call-home-eng", "BrunoHays/callhome-telephony",
    "SpeechDataAI/taiwanese-mandarin-conversational-speech", "shunyalabs/lao-speech-dataset", "laosweed/lao-data-speech",
    "superfish1021/lao-speech-dataset", "jbdc1/lao_asr_merged",
]
QUERIES = ["mandarin spontaneous", "chinese dialogue speech", "magicdata", "magichub", "thai dialogue", "lao conversation", "lao voice", "hindi spontaneous", "japanese spontaneous", "english spontaneous dialogue", "podcast speech asr",
           "thai conversation", "thai conversational", "thai spontaneous", "isan speech", "isan conversational",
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
