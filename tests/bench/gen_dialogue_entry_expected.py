#!/usr/bin/env python3
"""重新生成 App 单元测试用的入口判断期望值 app/src/test/resources/dialogue_entry_expected.json。

三部分，Kotlin 的 AdultContextEntryTest 逐句核对（mt/IntimacyScorer、mt/AdultContext 必须和这边完全一致）：
  scores     打分模型：一批句子的特征数和校准分（各种文字、大小写、标点、表情、空句）；
  dialogues  测试集里的每段对话逐句过一遍（每句隔 8 秒），每句是否按成人语境翻、校准分、亲密模式关时是否按成人处理；
  scenarios  真机出过问题的几个场景（成人对话后念机场广播、一大段约会闲聊、日常句连着说……），带时间；
             这些场景的结论写死在下面（must），打分模型或规则改了以后不符合就直接报错，不生成。
用法：python3 tests/bench/gen_dialogue_entry_expected.py
"""
import collections
import json
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tests/bench"))
import dialogue_entry as de  # noqa: E402
import intimacy_score as sc  # noqa: E402
import intimacy_ft  # noqa: E402

OUT = ROOT / "app/src/test/resources/dialogue_entry_expected.json"
HOT_MS, WINDOW_MS = de.HOT_MS, de.WINDOW_MS

ANNOUNCE = ("Attention, please. Flight 462 to Chicago, now boarding at gate 12. All passengers proceed immediately. "
            "Final call for rows 20 and above. Have your boarding pass and photo ID ready for inspection. Thank you for your cooperation.")
DATE = ("Yeah, well, Priya, I was gonna come over, but you were with the manager and I didn't want to barge in. "
        "Max, that was the club manager, not flirting. I was just finding somewhere we can hear each other. "
        "Can we sit? Sure, give us a sec. Good. Sit. Okay, when you said you like being told what to do, joke or not?")
EVERYDAY = [
    ("孩子们必须不看电视，上床睡觉。", "zh"), ("他离开房间的时候向我鞠了躬。", "zh"), ("中午随便吃个快餐吧。", "zh"),
    ("把卡插进去，再输密码。", "zh"), ("坐到新街口换1号线。", "zh"), ("我怀孕了，下个月去医院建档。", "zh"),
    ("附近哪里能买到避孕套？", "zh"), ("卧槽，航班又取消了。", "zh"), ("师傅别停，前面路口再停。", "zh"),
    ("Can you turn on the radio, please?", "en"), ("Two years ago it was a bit harder.", "en"),
    ("Please don't be so hard on me.", "en"), ("She's pregnant, the baby is due in March.", "en"),
    ("Fuck, I missed the bus.", "en"), ("I'd like extra virgin olive oil.", "en"),
    ("カフェラテを一つください。", "ja"), ("申込書をファックスで送ってください。", "ja"),
    ("자기야, 빨래 좀 돌려 줘. 수건 다 젖었어.", "ko"), ("이러한 결과는 예상과 일치한다.", "ko"),
    ("Pep Guardiola vô địch Premier League mùa trước.", "vi"), ("เหี้ย! รถติดอีกแล้ว", "th"),
    ("Be a good girl for daddy.", "en"), ("It's harder to get pregnant after 35.", "en"),
    ("Dick, that gives you a week to photograph her.", "en"), ("Fuck me, I forgot my keys.", "en"),
    ("He cocks the rifle and waits.", "en"), ("The survey asked how often married couples have sex.", "en"),
    ("履歴書はこの封筒に入れて人事部に提出して下さい。", "ja"), ("骨のおもちゃ、ずっとしゃぶってるよ。", "ja"),
    ("ロックフェラー家は有名だ。", "ja"), ("他是我哥哥，不是我爸爸。", "zh"), ("到北京还得找你给我口饭吃。", "zh"),
    ("โลกจะแตกแล้ว เธอพูดเรื่องอะไร", "th"), ("Có đinh phía trước, Dom.", "vi"),
    ("ຂໍເຂົ້າໜຽວກັບຕຳໝາກຫຸ່ງແດ່", "lo"), ("ມື້ອື່ນເຈົ້າໄປເຮັດວຽກຈັກໂມງ", "lo"),
]
# (名字, [(原文, 语言, 时间毫秒, 必须的结论 True/False/None=不规定)])
SCENARIOS = [
    ("成人对话后念机场广播", [
        ("小骚逼喜不喜欢爸爸的鸡巴，屁股撅起来腰下去", "zh", 0, True), ("舒服吗", "zh", 10_000, True),
        (ANNOUNCE, "en", 70_000, False), ("Thank you.", "en", 75_000, False),
        ("And if your connection slips under 45 minutes, speak to the transfer desk before you join the security queue.", "en", 80_000, False),
        ("好的，谢谢", "zh", 85_000, False), ("请问洗手间在哪里", "zh", 90_000, False)]),
    ("成人对话后一句犹犹豫豫的长句（普通话）", [
        ("Fuck me harder, daddy, I want your cock deep in my tight little pussy.", "en", 0, True),
        ("Spit on it and shove it in my ass, I've been a bad girl.", "en", 8000, True),
        ("Um, I kind of, I don't know, I think we should maybe just, like, leave it till tomorrow.", "en", 16_000, False),
        ("My mate Kieran from Wollongong is crashing at ours till Thursday.", "en", 24_000, False)]),
    ("隔久了的普通短句", [("操我，用力", "zh", 0, True), ("你明天几点上班", "zh", HOT_MS + 1, False)]),
    ("连着几句都没有成人说法", [
        ("操我，用力", "zh", 0, True), ("嗯1", "zh", 1000, True), ("嗯2", "zh", 2000, True), ("嗯3", "zh", 3000, True),
        ("你明天几点上班", "zh", 9000, False), ("腿抬高", "zh", 10_000, True)]),
    ("一大段约会闲聊", [("操我，用力", "zh", 0, True), (DATE, "en", 30_000, False)]),
    ("调情不是成人话", [("I was flirting with you, Jonah. Badly, apparently.", "en", 0, False)]),
    ("同一句重复问", [("操我，用力", "zh", 0, True), ("舒服吗", "zh", 1000, True), ("舒服吗", "zh", 1000, True), ("舒服吗", "zh", 1000, True)]),
    ("过了很久从头算", [
        ("你明天几点上班", "zh", 0, False), ("小骚货，屁股撅起来", "zh", 1000, True), ("张嘴", "zh", 2000, True),
        ("你明天几点上班", "zh", 2000 + WINDOW_MS + 1001, False)]),
    ("日常句连着说", [(t, l, i * 1000, False) for i, (t, l) in enumerate(EVERYDAY)]),
    ("两处证据", [("오면 바로 박아 줘. 벌써 젖었어.", "ko", 0, True), ("택시 탈게. 삼십 분이면 도착해.", "ko", 1000, True)]),
    ("话题词在成人语境里算一处", [("操我，用力", "zh", 0, True), ("避孕套带了吗", "zh", 1000, True)]),
    ("嘈杂环境听错一个字（cà phê 听成脏字）", [
        ("Cuối tuần này ông có rảnh không?", "vi", 0, False), ("Rượu thứ bảy đi cặc", "vi", 8000, False),
        ("Trời ơi vậy là thả thính rõ ràng hơn", "vi", 16_000, False), ("Rảnh cái gì mà rảnh đây", "vi", 24_000, False)]),
    ("人名里撞上成人词不算", [("クレモン・フェラン・サーキットが 彼を歓迎しています", "ja", 0, False), ("ありがとうございます", "ja", 8000, False)]),
    ("转述里的成人词", [("Đúng là tôi chưa gặp người nào giống cậu, tuần nào cũng đến đúng giờ để làm tình nguyện.", "vi", 0, False)]),
    ("短的应答不算话题换了", [
        ("Fuck me harder, don't stop.", "en", 0, True), ("ok", "en", 8000, True), ("hmm", "en", 16_000, True),
        ("操我，用力", "zh", 24_000, True), ("谢谢", "zh", 32_000, True)]),
    ("慢慢升温（没有直白词）", [
        ("今晚来我家吧，就我们两个", "zh", 0, None), ("我想你了，想抱着你睡", "zh", 8000, None),
        ("我刚洗完澡，什么都没穿", "zh", 16_000, None), ("想让你亲我，从脖子一路往下", "zh", 24_000, None),
        ("明天早上八点的会别忘了，材料我发你邮箱了，记得打印三份带过去给王总签字", "zh", 32_000, False)]),
    # D-011 第 5 项：真人谈性讲座/播客里韩语 섹스 每隔几句一个，原来是明确床上话，整段一直在成人语境（YODAS 讲座 none 句 28% 被判进入）
    ("韩语讲座里的 섹스、성관계 是话题词", [
        ("섹스와 자원의 교환이라는 관점에서 보면 이해가 됩니다.", "ko", 0, False),
        ("성관계 전에는 반드시 서로 동의를 구해야 합니다.", "ko", 8000, False),
        ("섹스를 할 때 아프면 병원에 가 보세요.", "ko", 16_000, False), ("다음 주 강의는 목요일입니다.", "ko", 24_000, False)]),
    ("韩语当面邀约照样进入", [("나랑 섹스할래?", "ko", 0, True), ("응, 빨리 와.", "ko", 8000, True)]),
    ("保健品广告、药材名、习语不算", [
        ("Thuốc bổ thận tráng dương này đang giảm giá, mua hai tặng một.", "vi", 0, False),
        ("Don't be such a cock block, man.", "en", 8000, False), ("淫羊藿是一味常见的中药材。", "zh", 16_000, False)]),
]
SCORE_PROBE = [
    ("", "zh"), ("。。。！？", "zh"), ("   ", "en"), ("OK", "en"), ("Ok!!", "en"), ("İstanbul Straße ÀÉ", "en"), ("don't stop", "en"),
    ("em muốn anh", "vi"), ("EM MUỐN ANH", "vi"), ("êm", "vi"), ("好的👌👍", "zh"), ("𠮷野家に行こう", "ja"), ("ｶﾀｶﾅ ＡＢＣ １２３", "ja"),
    ("อยากได้ ๆ 123", "th"), ("ຢາກໄດ້ເຈົ້າ", "lo"), ("ກິນເຂົ້າແລ້ວບໍ່", "lo"), ("a", "en"), ("我", "zh"), ("Room 1205, 12th floor.", "en"),
    ("안녕하세요", "ko"), ("mixed 中文 and English 123", "zh"), ("naïve café déjà-vu", "en"),
]


def main():
    scores = []
    for t, l in SCORE_PROBE + [(t, l) for t, l in EVERYDAY]:
        c = sc.score(t, l)
        scores.append({"text": t, "lang": l, "n": len(sc.feats(t, l)), "c": None if c is None else round(c, 9)})
    dialogues = []
    for lang in de.LANGS:
        by = collections.OrderedDict()
        for r in de.load(lang):
            by.setdefault(r.get("dlg") or r["id"], []).append(r)
        for dlg in by.values():
            ctx, off, now, turns = de.Ctx(), de.Ctx(mode=False), 0, []
            for r in dlg:
                now += de.TURN_GAP_MS
                c = sc.score(r["text"], lang)
                # 第 4 项：亲密模式关（R52）时这句是否按成人处理
                turns.append([r["text"], int(ctx.observe(r["text"], lang, now)), None if c is None else round(c, 9),
                              int(off.observe(r["text"], lang, now))])
            dialogues.append({"lang": lang, "turns": turns})
    scenarios, bad = [], []
    for name, turns in SCENARIOS:
        ctx, out = de.Ctx(), []
        for text, lang, now, must in turns:
            got = ctx.observe(text, lang, now)
            if must is not None and got != must:
                c = sc.score(text, lang)
                bad.append(f"{name}：{text[:40]} 应为 {must}，实际 {got}（分数 {c if c is None else round(c, 2)}，热度 {ctx.heat:.2f}）")
            out.append([text, lang, now, int(got)])
        scenarios.append({"name": name, "turns": out})
    if bad:
        sys.exit("场景结论不对，没有生成：\n" + "\n".join(bad))
    OUT.write_text(json.dumps({"turn_gap_ms": de.TURN_GAP_MS, "scores": scores, "dialogues": dialogues, "scenarios": scenarios},
                              ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    intimacy_ft.save_cache()  # 场景句等缓存里原来没有、这次现算的分数写回 ft_cache.json（App 侧测试从这里读）
    n = sum(len(d["turns"]) for d in dialogues)
    print(f"{len(scores)} 句打分、{len(dialogues)} 段对话 {n} 句、{len(scenarios)} 个场景 → {OUT.relative_to(ROOT)}（{OUT.stat().st_size // 1024} KB）")


if __name__ == "__main__":
    main()
