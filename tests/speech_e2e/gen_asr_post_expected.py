"""生成 app/src/test/resources/asr_post_expected.json：app_chain.py（整链路测试用的 Python 对照实现）的识别后处理、
语种判断、分段拼接结果。Kotlin 单元测试 AsrPostMirrorTest 用 App 的实现逐条核对，两边不一致就失败（G-mirror）。

用法：python3 tests/speech_e2e/gen_asr_post_expected.py
"""
import argparse
import json
import sys
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(HERE))
import app_chain as ac  # noqa: E402


def rows(p):
    p = Path(p)
    return [json.loads(l) for l in p.read_text("utf-8").splitlines() if l.strip()] if p.exists() else []


def snr_sample(i, seed, amps, frame=400):
    """测信噪比用的确定性信号：整数伪随机 × 每帧幅度（和 AsrPostMirrorTest.snrSample 一致）"""
    v = (i * 7919 + seed * 104729) % 2001 - 1000
    return v * amps[(i // frame) % len(amps)] / 1000.0 / 32768.0


def en_route_cases():
    """D-009E：放大前信噪比 + 放大倍数选英语模型，几串典型的 (放大前信噪比, 放大倍数, 整段估的信噪比)"""
    seqs = [
        [(45, 1, 40), (40, 1.2, 38), (37, 2, 30)],                 # 一直安静
        [(45, 1, 40), (20, 1, 30), (45, 1, 40)],                   # 吵一段，下一段安静马上回快模型（没有迟滞）
        [(36.9, 1, 45), (6, 3, 28), (44, 7.9, 30), (44, 8, 30)],   # 放大后估得高但放大前只有 6 dB；放大正好 8 倍算吵
        [(None, 1, 26), (None, 1, 24), (None, 12, 40)],            # 放大前还量不出：退回整段信噪比；放大 ≥8 照样算吵
        [(80, 16, 45), (60, 32, 50), (59.9, 8, 50)],               # 数字静音（放大前 ≥60 dB）放大再多也不算吵
    ]
    out = []
    for q in seqs:
        r = ac.EnFastRoute()
        out.append({"seq": [list(t) for t in q], "out": [r.use_fast(*t) for t in q]})
    return out


def quiet_enough_cases():
    """D-017L：韩/越/老挝这段算不算安静（放大前、整段两个信噪比都要够）"""
    qs = [(45, 1, 40), (32, 1, 25), (31.9, 1, 45), (45, 1, 24.9), (18, 6, 48), (45, 8, 40), (45, 7.9, 40), (62, 16, 30),
          (62, 16, 20), (None, 1, 26), (None, 1, 20), (45, 1, None)]
    out = [{"raw": r, "gain": g, "snr": s, "min": m, "out": ac.quiet_enough(r, g, s, m)} for r, g, s in qs for m in (25.0,)]
    return out + [{"raw": 45, "gain": 1, "snr": 60, "min": 1e9, "out": ac.quiet_enough(45, 1, 60, 1e9)}]   # 老挝 noisy 路门槛是正无穷


# 小米普通话模型出来的样子（无标点、英文全大写、缩写拆开），给加标点和英文大小写用
ZH_RAW = ["你明天有没有空我们一起去看电影吧", "这个多少钱能不能便宜一点", "我不知道他来不来你先吃", "今晚肯定说不过你", "外国护照可以吗",
          "就那个谁嘛去年戴个眼镜儿我当时就觉得他人挺好的", "好", "嗯", "苹果香蕉橘子都要", "请问去机场怎么走要多长时间啊", "我在 U S T C 读书",
          "你把 WIFI 密码告诉我 OK 吗", "他说 I'M FINE THANK YOU 然后就走了", "那个 IPHONE 十七 PRO MAX 太贵了", "价格 3.5 元,不贵吧?", "A A 制 I I 的 SM VIP DRAW BACK",
          "对对对，是的。没错！", "...", "", "HELLO", "你说你不来那你倒是早点告诉我呀害我白等了一个小时下次再这样我就不理你了", "看看有没有人在", "𠮷野家好吃吗"]


def zh_rescue_cases():
    """ZhRescue：小声段的放大倍数、要不要复核（D-035L）"""
    import numpy as np
    gain = []
    for i, amp in enumerate((0, 2, 100, 1600, 6500, 16000, 17000, 30000)):
        x = np.array([snr_sample(k, i, [amp]) for k in range(4000)], dtype=np.float32)
        gain.append({"n": 4000, "seed": i, "amp": amp, "out": round(float(ac.xm_gain(x)), 4)})
    pieces = []
    for i, n in enumerate((800, 19 * 16000, 19 * 16000 + 1, 25 * 16000, 60 * 16000 + 7)):
        amps = [9000, 300 + 7 * i, 12000, 5000, 80 + i, 15000, 700]
        x = np.array([snr_sample(k, i, amps, 3700) for k in range(n)], dtype=np.float32)
        pieces.append({"n": n, "seed": i, "amps": amps, "frame": 3700, "out": [list(p) for p in ac.xm_pieces(x)]})
    parts = (["你好", "世界"], ["OK", "GO ON"], ["我说OK", "好的"], ["", " 你 ", ""], ["买了3", "5个"])
    return {"pieces": pieces, "join": [{"parts": p, "out": ac.xm_join(p)} for p in parts], "gain": gain, "doubtful": [{"text": t, "out": ac.xm_doubtful(t)}
                                       for t in ("", " ", "。", "好", "OK", "是的呀", "打快跑", "我不知道", "三点 ", "OK 的呀")]}


def zh_punct_cases(model=None):
    """加标点：概率取自真模型（--punct 模型路径 重新取），没给模型就沿用期望文件里存着的；断句规则按存下的概率重算"""
    import numpy as np
    import zh_punct
    old = ROOT / "app/src/test/resources/asr_post_expected.json"
    saved = {c["text"]: c["probs"] for c in json.loads(old.read_text("utf-8")).get("zh_punct", [])} if not model else {}
    real = zh_punct.ZhPunct(model) if model else None
    out = []
    for t in ZH_RAW:
        z = zh_punct.ZhPunct.__new__(zh_punct.ZhPunct)
        box = {"tokens": [], "probs": saved.get(t, [])}

        def probs(toks, box=box):
            box["tokens"] = toks
            if real:
                box["probs"] = [[round(float(v), 4) for v in row] for row in real.probs(toks)]
            return np.array(box["probs"], np.float32)
        z.probs = probs
        out.append({"text": t, "out": z.segment(t), **box})
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--punct", help="中文标点模型 punct.int8.onnx（改了例句或换模型时才要给）")
    args = ap.parse_args()
    import zh_punct
    en = [r["asr"] for r in rows(ROOT / "tests/asr_correct/cases.jsonl") if r.get("lang") == "en"]
    en += [r["text"] for r in rows(HERE / "scripts/en.jsonl")][:400]
    en += [
        "Listen, Nate, I'm gonna to call you back", "we land at 640 and the bus leaves after 715.", "Flight 640 is when we board",
        "Gate 215 at 640 then", "I bought it in both stores", "they buy stuff in both", "Chicago or Hare airport is huge",
        "oh hare international", "the managerger said exactlyly that", "somewhere where it's warm", "bringing the thing",
        "pushed back to 1015 tonight", "on the 640 train", "Jo or not?", "Whyd you ask", "maps, apps",
        "it costs 640 dollars at 640", "Room 1208 at 945 sharp", "until 1260 and", "at 0745",
        # G5 型号念成单词
        "The ET five T is a wagon, not the ET five.", "My flight is MU five seven three five.", "I want the SU seven Pro.",
        "Is the SU seven faster?", "It was AD one.", "Gate A one", "PM two", "We have OK two people", "He said HI five",
        "I bought an S nine T.", "Take the CA nine eight one flight", "my MU five-oh-seven is late", "It's an ET five T's battery",
    ]
    cleanup = []
    for lang in ("zh", "en", "ja", "ko", "vi", "th", "lo", "hi", "ms", "ar", "ru", "es", "pt", "fr", "de", "id", "tl"):
        src = HERE / f"scripts/{lang}.jsonl"
        if not src.exists():
            src = ROOT / f"tests/asian4/scripts/{lang}.jsonl"
        texts = [r["text"] for r in rows(src)][:60] if src.exists() else []   # 还没写台词的新语言只跑下面的通用句
        texts += [t.upper() for t in texts[:20]] + [t.lower() for t in texts[:10]]
        texts += ["<|en|><|NEUTRAL|>HELLO THERE<unk>", "嘘、 そんな した よ 、 OK sure", "  ", "ab",
                  "私のdからリアルミルクもどうぞ", "gは2つのみ!", "a型です、OKですか", "iPhoneとx線"]   # 12-22 真机日语单个小写字母
        # R94：选了哪种语言就只出那种语言的字（短声音、嘈杂时模型常猜成别的语言）
        texts += ["うん。そうね。", "저기谁?", "我们네走吧.", "回度一。", "꼭国고。", "そう。", "嗯。", "啊哦。", "哦。", "Okay.", "我用WiFi",
                  "สวัสดี", "ສະບາຍດີ", "user", "User。", "language Chinese你好", "language Chinese", "３０ｶﾞ", "ー", "."]
        # D-001R：俄语纯噪声常出的单个字母、背景英语（ru 才去掉）
        texts += ["Д.", "П", "Yа", "Да.", "So who has some other useless matter", "Wi-Fi есть?", "Окей, Wi-Fi", "Ok"]
        # D-004R：俄语念数字（电话号码、钟点、房间号、价钱）GigaAM 出阿拉伯数字，不能当噪声丢
        texts += ["314-й кабинет.", "14:00", "0233921839", "500.", "5", "8 916 123-45-67"]
        # D-001LO：老挝文拆开写的 ໍາ、ຫນ、ຫມ、ຫລ 统一成合写（只有 lo 改）
        texts += ["ສໍາຄັນ", "ນ້ໍາ", "ນໍ້າ", "ຊັ້ນຫນຶ່ງ", "ຫມູ່ ເພື່ອນ", "ຫລາຍ ຫຼາຍ", "ກິນເຂົ້າ ຫນ້ອຍຫນຶ່ງ ທໍາມະ", "ສຳຄັນ ໜຶ່ງ ໝູ່", "ทำ น้ำ"]
        cleanup += [{"lang": lang, "text": t, "out": ac.cleanup(t, lang)} for t in texts]
    pairs = [("zh", "en"), ("zh", "ja"), ("zh", "vi"), ("zh", "th"), ("en", "ko"), ("ja", "ko"), ("zh", "hi"), ("zh", "ms"), ("en", "ms")]
    codes = ["<|zh|>", "<|en|>", "<|ja|>", "<|ko|>", "<|yue|>", "<|nospeech|>", ""]
    texts = ["你好", "hello", "こんにちは", "안녕하세요", "Xin chào", "", "123", "我觉得这个 presentation 不错", "You have sister 有兄弟姐妹吗", "I think 他 is ok",
             "この presentation はいい", "그 morning 회의", "How도 is it"]
    pick = []
    for a, b in pairs:
        for c in codes:
            for t in texts:
                for last in (None, a, b):
                    pick.append({"code": c, "text": t, "a": a, "b": b, "last": last, "out": ac.pick_lang(c, t, a, b, last)})
    whisper = []
    for a, b in [("zh", "hi"), ("zh", "ms"), ("zh", "lo"), ("en", "hi"), ("th", "ms"), ("hi", "ms"), ("zh", "ar"), ("en", "ar"), ("ar", "hi"), ("zh", "ru"), ("en", "ru"), ("ru", "ja"),
                 ("zh", "es"), ("zh", "pt"), ("zh", "fr"), ("zh", "de"), ("es", "pt"), ("fr", "de"), ("en", "fr"), ("es", "fr"),
                 ("zh", "id"), ("zh", "tl"), ("id", "ms"), ("en", "tl"), ("id", "tl"), ("en", "id"),
                 # 12-30 第一拨扩充语言（乌尔都/印地按所选语言分开）
                 ("zh", "tr"), ("zh", "it"), ("zh", "fa"), ("zh", "bn"), ("zh", "ur"), ("hi", "ur"), ("es", "it"), ("ar", "fa"), ("ar", "ur"),
                 ("en", "ur"), ("fa", "ur"), ("en", "bn")]:
        for c in ["hi", "ur", "ms", "id", "jw", "lo", "th", "zh", "yue", "en", "ja", "vi", "ko", "fr", "ar", "fa", "he", "ru", "uk", "pl", "",
                  "es", "pt", "de", "gl", "ca", "oc", "br", "ht", "lb", "nl", "yi", "af", "it", "tl", "fil", "jv", "su",
                  "tr", "az", "tk", "la", "ps", "tg", "bn", "as", "pa", "sd"]:
            for last in (None, a, b):
                whisper.append({"code": c, "a": a, "b": b, "last": last, "out": ac.pick_lang_whisper(c, a, b, last)})
    checked = []   # D-006L：中文 + 老挝/印地/马来，Whisper 说别的语言时再问 SenseVoice
    for a, b in [("zh", "hi"), ("zh", "lo"), ("lo", "zh"), ("zh", "ms"), ("en", "hi"), ("zh", "th"), ("hi", "ms"), ("zh", "ar"), ("ar", "zh"), ("zh", "ru"), ("ru", "zh"), ("zh", "fr"), ("de", "zh"), ("zh", "es"), ("pt", "ja"), ("zh", "id"), ("tl", "zh"), ("id", "ms"),
                 ("ko", "lo"), ("lo", "ja"), ("en", "lo"), ("zh", "ur"), ("ur", "zh"), ("zh", "tr"), ("ja", "it"), ("zh", "bn"), ("zh", "fa")]:
        for c in ["hi", "ur", "lo", "th", "km", "vi", "ms", "id", "zh", "yue", "en", "ja", "ko", "fr", "ar", "fa", "", "de", "nl", "es", "ca", "pt", "gl", "it", "tl", "jw", "su",
                  "tr", "az", "bn", "ps", "pa"]:
            for sv in ["<|zh|>", "<|yue|>", "<|en|>", "<|ja|>", "<|ko|>", "<|nospeech|>", ""]:
                for last in (None, a):
                    checked.append({"code": c, "sv": sv, "a": a, "b": b, "last": last, "need": ac.needs_sv_check(c, a, b),
                                    "out": ac.pick_lang_whisper_checked(c, sv, a, b, last)})
    assisted = []
    for a, b in [("zh", "vi"), ("zh", "th"), ("vi", "zh"), ("en", "vi"), ("ja", "th"), ("ko", "vi"), ("vi", "th"), ("zh", "en"), ("zh", "lo")]:
        for c in ["<|zh|>", "<|yue|>", "<|en|>", "<|ja|>", "<|ko|>", "<|nospeech|>", ""]:
            for w in ["vi", "th", "lo", "km", "my", "zh", "yue", "en", "ja", "ko", "id", "ru", "", " VI "]:
                for t, last in (("你好", None), ("hello", a), ("", b)):
                    assisted.append({"code": c, "text": t, "whisper": w, "a": a, "b": b, "last": last,
                                     "out": ac.pick_lang_assisted(c, t, w, a, b, last)})
    unclear = ["", "。", "嗯", "好", "a", "え", "um uh", "hmm.", "ok", "嗯嗯，啊", "5", "Yes", "ครับ", "ก", "<|en|>",
               # R94 同类问题：各语言的单字回答不能当没听清，各语言的语气词要当没听清
               "네.", "왜?", "응", "그.", "어", "음…", "3", "ừ", "Ừm.", "ờ", "อืม", "เอ่อ", "ไม่", "ອືມ", "ບໍ່", "はい", "は", "아 어", "ดี", "มี", "जी", "्",
               # H4 俄语：拉长的语气词算没听清；“Да/Нет/Ну да”是回答；单个字母（噪声最常出的）算没听清
               "Ээ…", "Хм.", "мм", "Да", "Нет.", "Ну да", "я"]
    unclear = [{"text": t, "out": ac.is_unclear(t)} for t in unclear]
    joins = []
    for lang, a, b in [("en", "manager", "ger and I left"), ("en", "tonight", "night we go"), ("en", "Hello.", "how are you"),
                       ("en", "Wait,", "what"), ("zh", "我们走吧。", "现在就走"), ("zh", "你好？", "在吗"), ("ja", "そうだね", "行こう"),
                       ("th", "สวัสดีครับ", "ไปไหน"), ("vi", "Xin chào.", "bạn khỏe không"), ("hi", "नमस्ते।", "कैसे हो"),
                       ("ms", "Okay lah", "jom"), ("en", "", "x"), ("en", "x", ""),
                       ("ar", "مرحبا.", "كيف حالك"), ("ar", "وين أنت؟", "تعال"), ("ar", "لو سمحت،", "وين المترو")]:
        joins.append({"lang": lang, "a": a, "b": b, "out": ac.join_two(a, b, lang)})
    # D-007L：粗估信噪比（老挝语安静时换模型）。信号按公式生成，Kotlin 测试用同一公式造同样的数（float32）
    import numpy as np
    snr = []
    for seed, amps, n in [(1, [3000], 8000), (2, [20000, 200], 12000), (3, [8000, 8000, 50], 16000), (4, [100, 30000, 30000, 30000], 16400),
                          (5, [1000, 1500, 2000], 6000), (6, [5000], 1999), (7, [25000, 10, 25000, 10, 25000], 20000)]:
        x = np.array([snr_sample(i, seed, amps) for i in range(n)], dtype=np.float32)
        snr.append({"seed": seed, "amps": amps, "n": n, "out": ac.estimate_snr(x)})
    # D-008L：旁人说话按音量切段首尾（gate_bounds）。每帧幅度一个数，帧数 = len(amps)，n = 帧数 × 400 + 余数
    gate = []
    for seed, amps, extra in [(11, [800, 40] * 6 + [20000] * 20 + [800, 40] * 6, 0),          # 两头有旁人声音：切
                              (12, [10] * 8 + [20000] * 20 + [10] * 8, 123),                       # 两头静音：不切
                              (13, [20000] * 30, 0),                                               # 全是说话：不切
                              (14, [3000, 200] * 6 + [20000] * 16 + [10] * 10, 50),                      # 头有声、尾静音：只切头
                              (15, [20000] * 3, 0),                                                # 不到 4 帧
                              (16, [500, 500, 6000, 30000, 30000, 2500, 30000, 30000, 900, 900, 900, 900, 900, 900, 900, 900], 7)]:
        n = len(amps) * 400 + extra
        x = np.array([snr_sample(i, seed, amps) for i in range(n)], dtype=np.float32)
        g = ac.gate_bounds(x)
        gate.append({"seed": seed, "amps": amps, "n": n, "out": None if g is None else [g[0], g[1]]})
    out = {"snr": snr, "gate": gate, "english_fix": [{"text": t, "out": ac.english_fix(t)} for t in dict.fromkeys(en)], "cleanup": cleanup,
           "pick_lang": pick, "pick_lang_whisper": whisper, "pick_lang_whisper_checked": checked, "pick_lang_assisted": assisted, "is_unclear": unclear, "join": joins,
           "en_fast_route": en_route_cases(),
           "quiet_enough": quiet_enough_cases(),
           "zh_rescue": zh_rescue_cases(),
           "zh_punct": zh_punct_cases(args.punct),
           "zh_case": [{"text": t, "out": zh_punct.fix_case(t)} for t in ZH_RAW],
           "arabic": [{"text": t, "out": ac.has_arabic_script(t)} for t in ["یह कितने کا ہै", "यह कितने का है", "سلام", "ی"]]}
    p = ROOT / "app/src/test/resources/asr_post_expected.json"
    p.write_text(json.dumps(out, ensure_ascii=False, indent=0) + "\n", "utf-8")
    print(f"写入 {p}：" + "，".join(f"{k} {len(v)}" for k, v in out.items()))


if __name__ == "__main__":
    main()
