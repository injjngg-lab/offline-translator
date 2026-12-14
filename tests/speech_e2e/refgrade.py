"""每条测试语料的参考答案来源和质量等级（12-14 用户要求：真人集尽量有人工标注/权威参考，每条标来源和等级，分档统计）。

等级：
  A  人工转写 + 人工中文（或中文源句的人工外语）平行译文 → 识别和翻译都打分（翻译只用这一档打分）
  B  人工转写（专业标注 / 人工校对的测试集），没有人工译文 → 只算识别分
  C  弱参考：字幕自动对齐、众包未复核、来源不明 → 只算识别分，报告里单列、降权看
  S  合成补缺台词：我们写的台词 + 中文参考（成人话题、快语速、旅行关键信息、真机原文），音频是合成的 → 识别分 + 关键信息命中，
     译文质量只作参考（参考译文不是第三方人工）
新语料加进 fetch_real.SOURCES 时，在 CORPUS 里登记一行；没登记的按 C 处理。
"""

# corpus → (等级, 参考来源说明)
CORPUS = {
    # 跨语言平行（FLoRes 句子，专业译员）：转写人工，中文/各语译文人工
    "fleurs": ("A", "FLEURS 人工转写 + FLoRes-200 专业人工平行译文"),
    "covost_en_zh": ("A", "CoVoST 2 英→中：Common Voice 英语朗读 + 专业人工中文译文"),
    "covost_zh_en": ("A", "CoVoST 2 中→英：Common Voice 中文朗读 + 专业人工英文译文"),
    # 中文
    "wenetspeech_net": ("B", "WenetSpeech test_net 人工标注测试集"),
    "wenetspeech_meeting": ("B", "WenetSpeech test_meeting 人工标注测试集"),
    "kespeech": ("B", "KeSpeech 人工转写（方言口音普通话）"),
    "magicdata_ramc": ("B", "MagicData-RAMC 人工转写对话"),
    # 英语
    "edacc": ("B", "EdAcc 人工转写"),
    "ami_ihm": ("B", "AMI 会议人工转写"),
    "earnings22": ("B", "Earnings-22 人工转写"),
    "svarah": ("B", "Svarah 人工转写"),
    "nigerian_en": ("C", "众包朗读（Common Voice 体系，未逐条复核）"),
    "peoples_speech": ("C", "People's Speech 弱监督转写"),
    "chime6": ("B", "CHiME-6 人工转写"),
    # 日语
    "reazonspeech": ("C", "ReazonSpeech：电视字幕自动对齐（测试集）"),
    "commonvoice": ("C", "Common Voice 众包朗读（文本是给定句子，录音未逐条复核）"),
    "hth_casual": ("B", "人工转写日常口语"),
    "jsut_jvs_cv": ("B", "JSUT/JVS 朗读脚本（录音按脚本念）"),
    # 越南语
    "bud500": ("C", "Bud500 弱监督转写"),
    "gigaspeech2": ("B", "GigaSpeech2 越南语测试集（人工校对）"),
    "lsvsc": ("B", "LSVSC 人工转写"),
    "vietmed": ("B", "VietMed 人工转写"),
    "fpt_fosd": ("C", "FPT Open Speech（来源转写质量不一）"),
    "vivos": ("B", "VIVOS 朗读脚本"),
    # 泰语
    "lotusdis": ("B", "LOTUSDIS 人工转写"),
    "gowajee": ("B", "Gowajee 人工转写"),
    "thai_elderly": ("B", "泰国老年人语音人工转写"),
    # 韩语
    "ksponspeech_clean": ("B", "KsponSpeech 评测集人工转写"),
    "ksponspeech_other": ("B", "KsponSpeech 评测集人工转写"),
    "zeroth": ("B", "Zeroth 朗读脚本"),
    # 老挝语
    "lao_thesis": ("B", "SiangLao 老挝语 ASR 数据集测试集（南/中/北口音、说话人标注，人工转写）"),
    "lao_thesis_dev": ("B", "SiangLao 老挝语 ASR 数据集 dev 集（人工转写）"),
    "lao_stt": ("C", "KitTzk 老挝语 STT 数据（来源未说明）"),
    # 印地 / 马来（暂停）
    "mucs_hinglish": ("B", "MUCS 2021 人工转写"),
    "indicvoices_conv": ("B", "IndicVoices 人工转写"),
    "lahaja": ("B", "Lahaja 人工转写"),
    "indicvoices_r": ("B", "IndicVoices-R 人工转写"),
    "csfleurs_hineng": ("B", "CS-FLEURS 人工转写"),
    "shrutilipi": ("C", "Shrutilipi 广播新闻自动对齐"),
    "malay_conv": ("B", "MagicData 马来语对话人工转写"),
}

GRADE_ZH = {"A": "A 人工转写+人工译文", "B": "B 人工转写", "C": "C 弱参考", "S": "S 合成台词"}


def grade(item):
    """返回 (等级, 来源说明)"""
    if item.get("source") == "synth":
        return "S", "合成补缺台词（我们撰写原文和中文参考，音频为真人音色克隆合成）"
    if item.get("ref_grade"):
        return item["ref_grade"], item.get("ref_src") or ""
    g, src = CORPUS.get(item.get("corpus") or "", ("C", "未登记来源"))
    return g, src


def target_and_ref(item):
    """翻译方向和人工参考译文：外语 → 中文（参考 zh）；中文 → 外语（参考取 refs 里按 id 轮换选一种外语，没有则 en）。
    没有人工参考时 ref 为空（这句只算识别分）。"""
    import zlib
    lang = item.get("lang")
    if lang != "zh":
        return "zh", item.get("zh") or ""
    refs = {k: v for k, v in (item.get("refs") or {}).items() if v and k != "zh"}
    if not refs and item.get("en"):
        refs = {"en": item["en"]}
    if not refs:
        return item.get("tgt") or "en", ""
    if item.get("tgt") in refs:
        return item["tgt"], refs[item["tgt"]]
    keys = sorted(refs)
    k = keys[zlib.crc32(str(item.get("id")).encode()) % len(keys)]
    return k, refs[k]
