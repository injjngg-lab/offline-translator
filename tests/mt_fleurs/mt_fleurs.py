"""中文 ↔ 英/日/泰/老挝/印地 文本翻译基准（人工参考译文，两个方向都测）。

为什么要有：整链路测试里“中→外”有人工参考的真人句每语只有 36–62 句（roadmap T1），而产品重心是 X↔中。
FLEURS 是多语平行的（同一个 id 在各语言里是同一句话的人工译文），所以中文句子在每种外语里都有人工参考。

数据：google/fleurs 测试集的 raw_transcription（CI 从 Hugging Face 下 parquet，只读文字列）。
每个外语取和中文共有的 id，固定种子抽 N 句；X→中 和 中→X 用同一批 id。

子命令：
  fetch  --out data.jsonl [--n 300]                     下载并配对 → 每行 {id, lang, zh, x}
  gen    --data data.jsonl --cli mt_cli --model m.gguf --cfg 名字 --dirs en2zh,zh2en,... --out out.jsonl [--n 300]
         提示词与 App 一致（prompts.base；不带术语表/成人引导，FLEURS 是新闻百科句）。环境变量 MT_TEMP=0 = 贪心。
  dlg    --out dlg.jsonl [--langs ...]                  日常口语对话台词（不含亲密类）→ 每行 {id, lang, zh, x, set:"dlg", dlg, zh_prev, x_prev}
         来源：tests/speech_e2e/scripts、tests/asian4/scripts 里每句带的人写中文（或英文）口语参考；zh.jsonl 的中文真机原文作中→英源句。
  gen    ... --variant base|ctx|talk                     base=单句（App 不带上文时）；ctx=带同段前 2 句（App 1.8B 涉及中文时的做法）；
         talk=ctx + “日常口语、像母语者平时说话、不要书面腔”引导（12-15 用户：语音表达要地道）
  score  --out-md r.md --out-json s.json --hist h.jsonl out1.jsonl ...   COMET（wmt22-comet-da）+ chrF + 每句耗时
"""
import argparse
import re
import collections
import json
import os
import random
import subprocess
import sys
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE.parent / "adult_dialogue"))
sys.path.insert(0, str(HERE.parent / "speech_e2e"))
# 12-30 第一拨再扩充语言（土意波孟乌）：App 还没接，prompts.LANGS 里没有，这里只给本工具补上语言名（接 App 时挪进 prompts.py）
WAVE1_LANGS = {"tr": ("土耳其语", "Turkish"), "it": ("意大利语", "Italian"), "fa": ("波斯语", "Persian"),
               "bn": ("孟加拉语", "Bengali"), "ur": ("乌尔都语", "Urdu")}
try:
    import prompts as _prompts
    for _k, _v in WAVE1_LANGS.items():
        _prompts.LANGS.setdefault(_k, _v)
except Exception:  # noqa  取数作业不装翻译依赖时也能跑
    pass

FLEURS = {"zh": "cmn_hans_cn", "en": "en_us", "ja": "ja_jp", "th": "th_th", "lo": "lo_la", "hi": "hi_in",
          "vi": "vi_vn", "ko": "ko_kr", "ms": "ms_my", "ar": "ar_eg", "ru": "ru_ru",
          "fr": "fr_fr", "de": "de_de", "es": "es_419", "pt": "pt_br", "id": "id_id", "tl": "fil_ph",
          "tr": "tr_tr", "it": "it_it", "fa": "fa_ir", "bn": "bn_in", "ur": "ur_pk"}   # 12-30 第一拨再扩充（土意波孟乌）
LANGS_DEFAULT = ["en", "ja", "th", "lo", "hi"]
NAMES = {"zh": "中", "en": "英", "ja": "日", "th": "泰", "lo": "老挝", "hi": "印地", "vi": "越", "ko": "韩", "ms": "马来", "ar": "阿拉伯", "ru": "俄",
         "fr": "法", "de": "德", "es": "西", "pt": "葡", "id": "印尼", "tl": "菲律宾",
         "tr": "土耳其", "it": "意大利", "fa": "波斯", "bn": "孟加拉", "ur": "乌尔都"}


def read_jsonl(p):
    return [json.loads(l) for l in Path(p).read_text("utf-8").splitlines() if l.strip()]


# ---------------------------------------------------------------- fetch
def fleurs_text(cfg, cache: Path):
    """一个 FLEURS 语言测试集：id → 原文（raw_transcription，同一 id 多个录音只取一次）"""
    import pyarrow.parquet as pq
    import urllib.request
    api = f"https://huggingface.co/api/datasets/google/fleurs/parquet/{cfg}/test"
    try:
        urls = json.loads(urllib.request.urlopen(api, timeout=60).read())
    except Exception as e:  # noqa
        print(f"  {cfg} 列分片失败（{e}），只用 0.parquet", flush=True)
        urls = [api + "/0.parquet"]
    out = {}
    for i, u in enumerate(urls):
        p = cache / f"{cfg}-{i}.parquet"
        if not p.exists():
            subprocess.run(["curl", "-fsSL", "--retry", "4", "-o", str(p), u], check=True)
        for r in pq.read_table(p, columns=["id", "raw_transcription"]).to_pylist():
            out.setdefault(int(r["id"]), r["raw_transcription"].strip())
        p.unlink()   # parquet 带录音，很大；读完就删
    print(f"  {cfg}: {len(out)} 句", flush=True)
    return out


def cmd_fetch(a):
    cache = Path(a.cache)
    cache.mkdir(parents=True, exist_ok=True)
    zh = fleurs_text(FLEURS["zh"], cache)
    rows = []
    for lang in a.langs.split(","):
        x = fleurs_text(FLEURS[lang], cache)
        ids = sorted(set(zh) & set(x))
        random.Random(20261215).shuffle(ids)
        for i in ids:
            rows.append(dict(id=i, lang=lang, zh=zh[i], x=x[i]))
        print(f"  中↔{NAMES[lang]}：共有 {len(ids)} 句", flush=True)
    with open(a.out, "w", encoding="utf-8") as fo:
        for r in rows:
            fo.write(json.dumps(r, ensure_ascii=False) + "\n")


# ---------------------------------------------------------------- dlg（日常口语对话）
ROOT = HERE.parents[1]
DLG_FILES = {l: [ROOT / f"tests/speech_e2e/scripts/{l}.jsonl", ROOT / f"tests/asian4/scripts/{l}.jsonl"]
             for l in ["en", "ja", "th", "lo", "hi", "vi", "ko", "ar", "ru", "fr", "de", "es", "pt", "id", "tl"]}


def cmd_dlg(a):
    rows = []
    for lang in a.langs.split(","):
        n0 = len(rows)
        if lang == "en":   # 中文台词（含真机原文）作中→英源句，英文台词（含真机原文）作英→中
            for r, x_field, zh_is_src in [(f, "text", False) for f in [ROOT / "tests/speech_e2e/scripts/en.jsonl"]] + \
                                         [(f, "en", True) for f in [ROOT / "tests/speech_e2e/scripts/zh.jsonl"]]:
                rows += _dlg_rows(r, lang, x_field, zh_is_src, a.intimate)
        else:
            for f in DLG_FILES.get(lang, []):
                if f.exists():
                    rows += _dlg_rows(f, lang, "text", False, a.intimate)
            sub = HERE / f"subs_{lang}.jsonl"   # 12-26 俄语：OpenSubtitles 字幕对照句（人工字幕译文当参考，只看分数参考，不作唯一依据）
            if sub.exists():
                for r in read_jsonl(sub):
                    if (r["kind"] == "adult") == bool(a.intimate):
                        rows.append(dict(id=r["id"], lang=lang, zh=r["zh"], x=r.get("x") or r[lang], set="subs-adult" if a.intimate else "subs",
                                         cat=None, dlg=None, only=None, zh_prev=[], x_prev=[]))
        print(f"  {NAMES[lang]}：{len(rows) - n0} 句", flush=True)
    with open(a.out, "w", encoding="utf-8") as fo:
        for r in rows:
            fo.write(json.dumps(r, ensure_ascii=False) + "\n")


# D-011L J7：上文带几句（App CONTEXT_TURNS=2），MTF_CTX_N=4/6 量多带上文的效果
CTX_N = int(os.environ.get("MTF_CTX_N", "2"))


def _dlg_rows(path, lang, x_field, zh_is_src, intimate=False):
    """zh_is_src=True：文件是中文台词（text=中文，en=英文参考），只用于中→英；否则 text=外语，zh=中文参考，两个方向都用。"""
    out, prev = [], collections.defaultdict(list)
    for r in read_jsonl(path):
        # 平时只测日常口语（亲密台词归成人入口线程）；--intimate（D-009L R34：选型要看成人用词）只取亲密台词
        if (r.get("cat") == "intimate") != intimate:
            continue
        zh, x = (r["text"], r.get(x_field)) if zh_is_src else (r.get("zh"), r["text"])
        if not zh or not x:
            continue
        p = prev[r.get("dlg", r["id"])]
        out.append(dict(id=r["id"], lang=lang, zh=zh, x=x, set="adult" if intimate else "dlg", cat=r.get("cat"), dlg=r.get("dlg"),
                        only="zh2" if zh_is_src else ("2zh" if lang == "en" else None),
                        zh_prev=[q[0] for q in p[-CTX_N:]], x_prev=[q[1] for q in p[-CTX_N:]]))
        p.append((zh, x))
    return out


# ---------------------------------------------------------------- gen
def parse_dir(d):
    s, t = d.split("@")[0].split("2")
    return s, t


def talk_prefix(t):
    import prompts
    return (f"这是两个人面对面的日常口语对话。请像{prompts.LANGS[t][0]}母语者平时说话那样翻译：自然、口语化、简短，"
            "该省略的省略，语气词和称呼按目标语言的习惯说法，不要书面腔，不要逐字直译。\n")


def make_prompt(variant, src, s, t, ctx):
    """base/ctx 与 App 的 OfflineTranslator.buildPrompt 一致（ctx = contextPrompt，只在涉及中文时带上文）"""
    import prompts
    # D-009L 每语挑最好的翻译模型（R34）：别家翻译模型用它们自己的官方提示词（不带上文）
    sn, tn = prompts.LANGS[s][1], prompts.LANGS[t][1]
    if variant == "milmmt":   # 小米 MiLMMT-46（Gemma3 底座，46 语含老挝）模型卡的格式
        return prompts.milmmt_prompt(src, s, t)
    if variant == "tg":       # Google TranslateGemma 模型卡的格式
        return (f"You are a professional {sn} ({s}) to {tn} ({t}) translator. Your goal is to accurately convey the meaning and "
                f"nuances of the original {sn} text while adhering to {tn} grammar, vocabulary, and cultural sensitivities.\n"
                f"Produce only the {tn} translation, without any additional explanations or commentary. "
                f"Please translate the following {sn} text into {tn}:\n\n\n{src}")
    if variant == "seedx":    # 字节 Seed-X-PPO-7B 模型卡格式（句末加目标语言标签）
        return f"Translate the following {sn} sentence into {tn}:\n{src} <{t}>"
    if variant == "galtransl":   # SakuraLLM GalTransl（galgame/轻小说日→中，题材含成人台词）模型卡提示词的意思（只用于日→中）
        return ("你是一个视觉小说翻译模型，可以通顺地使用给定的术语表以指定的风格将日文翻译成简体中文，并联系上下文正确使用人称代词，"
                "注意不要混淆使役态和被动态的主语和宾语，不要擅自添加原文中没有的特殊符号，也不要擅自增加或减少换行。\n"
                + f"根据以上术语表的对应关系和备注，结合历史剧情和上下文，将下面的文本从{prompts.LANGS[s][0]}翻译成{prompts.LANGS[t][0]}：\n{src}")
    use_ctx = variant in ("ctx", "talk", "ctxlk") and ctx and (s == "zh" or t == "zh")
    body = ("\n".join(ctx) + f"\n参考上面的信息，把下面的文本翻译成{prompts.LANGS[t][0]}，注意不需要翻译上文，也不要额外解释：\n" + src) \
        if use_ctx else prompts.base(src, s, t)
    return (talk_prefix(t) if variant == "talk" else "") + body


def cmd_gen(a):
    import prompts
    from e2e_bench import run_cli  # noqa
    data = read_jsonl(a.data)
    by = collections.defaultdict(list)
    for r in data:
        by[r["lang"]].append(r)
    jobs, meta = [], []
    for d in a.dirs.split(","):
        s, t = parse_dir(d)
        x = t if s == "zh" else s
        rs = [r for r in by[x] if not r.get("only") or (r["only"] == "zh2") == (s == "zh")]
        per_set = collections.Counter()   # --n 按集合各取（data=dlgadult 时口语、亲密台词各 n 句）
        for r in rs:
            per_set[r.get("set", "fleurs")] += 1
            if per_set[r.get("set", "fleurs")] > a.n:
                continue
            src, ref = (r["zh"], r["x"]) if s == "zh" else (r["x"], r["zh"])
            ctx = (r.get("zh_prev") if s == "zh" else r.get("x_prev")) or []
            jobs.append(make_prompt(a.variant, src, s, t, ctx))
            meta.append(dict(id=r["id"], dir=d, src=src, ref=ref, set=r.get("set", "fleurs"), cat=r.get("cat")))
    print(f"== {a.cfg}：{len(jobs)} 句（{a.dirs}）", flush=True)
    t0 = time.time()

    if a.model.startswith("vnx:"):   # D-009L：VoxNexus-MT-0.6B（T5Gemma2 编解码，自带运行库 voxnexus-mt.cpp；不含老挝）
        outs = vnx_translate(a, meta)
        from eval import clean  # noqa
        with open(a.out, "w", encoding="utf-8") as fo:
            for m, o in zip(meta, outs):
                fo.write(json.dumps(dict(m, cfg=a.cfg, hyp=clean(o["out"]), ms=o["total_ms"], first_ms=None, n_gen=None,
                                         raw=o.get("raw")), ensure_ascii=False) + "\n")
        print(f"== {a.cfg} 完成，用时 {time.time() - t0:.0f}s", flush=True)
        return

    if a.model.startswith("ct2:"):   # D-009L：NLLB 等 CTranslate2 模型（中→老挝 1.8B 要 94 个词元、5 秒；NLLB 的词表认老挝文）
        outs = ct2_translate(a, meta)
        from eval import clean  # noqa
        with open(a.out, "w", encoding="utf-8") as fo:
            for m, o in zip(meta, outs):
                fo.write(json.dumps(dict(m, cfg=a.cfg, hyp=clean(o["out"]), ms=o["total_ms"], first_ms=None,
                                         n_gen=o["n_gen"]), ensure_ascii=False) + "\n")
        print(f"== {a.cfg} 完成，用时 {time.time() - t0:.0f}s", flush=True)
        return

    if a.variant.endswith("lk"):  # 查表投机（D-008L）：和 App 同一份老挝文表，输出应和不查表逐字相同，只看快多少
        os.environ["MT_LOOKUP"] = str(Path(__file__).resolve().parents[2] / "app/src/main/assets/mt/lookup-lo.txt")
        os.environ.setdefault("MT_LOOKUP_K", "3")

    class A:  # run_cli 要的参数
        mt_cli, model, threads = a.cli, a.model, a.threads
    outs = run_cli(A, [j.replace("\n", "\\n") for j in jobs])
    from eval import clean  # noqa
    with open(a.out, "w", encoding="utf-8") as fo:
        for m, o in zip(meta, outs):
            fo.write(json.dumps(dict(m, cfg=a.cfg, hyp=clean(o["out"]), ms=o["total_ms"], first_ms=o.get("first_ms"),
                                     n_gen=o.get("n_gen"), prefill_ms=o.get("prefill_ms"), decode_ms=o.get("decode_ms"),
                                     n_draft=o.get("n_draft"), n_accept=o.get("n_accept")),
                                ensure_ascii=False) + "\n")
    print(f"== {a.cfg} 完成，用时 {time.time() - t0:.0f}s", flush=True)


NLLB_CODE = {"zh": "zho_Hans", "en": "eng_Latn", "ja": "jpn_Jpan", "vi": "vie_Latn", "th": "tha_Thai", "lo": "lao_Laoo",
             "hi": "hin_Deva", "ko": "kor_Hang", "ms": "zsm_Latn", "ar": "arb_Arab", "ru": "rus_Cyrl",
             "fr": "fra_Latn", "de": "deu_Latn", "es": "spa_Latn", "pt": "por_Latn",
             "id": "ind_Latn", "tl": "tgl_Latn",
             "tr": "tur_Latn", "it": "ita_Latn", "fa": "pes_Arab", "bn": "ben_Beng", "ur": "urd_Arab"}   # 12-30 第一拨再扩充


def ct2_translate(a, meta):
    """--model ct2:<转换好的目录>:<HF 分词器名>；一句一句翻（batch 1，和 App 一样），记每句耗时和生成词元数。"""
    import ctranslate2
    from transformers import AutoTokenizer
    _, d, tok_name = a.model.split(":", 2)
    tr = ctranslate2.Translator(d, device="cpu", compute_type="int8", intra_threads=a.threads)
    toks = {}
    outs = []
    for m in meta:
        s, t = parse_dir(m["dir"])
        if s not in toks:
            toks[s] = AutoTokenizer.from_pretrained(tok_name, src_lang=NLLB_CODE[s])
        tk = toks[s]
        src = tk.convert_ids_to_tokens(tk.encode(m["src"]))
        t0 = time.time()
        r = tr.translate_batch([src], target_prefix=[[NLLB_CODE[t]]], beam_size=1, max_decoding_length=256)
        hyp = r[0].hypotheses[0][1:]
        outs.append(dict(out=tk.decode(tk.convert_tokens_to_ids(hyp), skip_special_tokens=True),
                         total_ms=round((time.time() - t0) * 1000), n_gen=len(hyp)))
    return outs


def vnx_translate(a, meta):
    """--model vnx:<voxnexus-mt-cli 路径>:<gguf>；一句调一次命令行（含加载模型的时间，耗时偏大；另记一次空跑加载时间扣掉）。"""
    import subprocess
    _, cli, gguf = a.model.split(":", 2)

    def run(s, t, text):
        t0 = time.time()
        r = subprocess.run([cli, "--model", gguf, "--source", NLLB_CODE[s], "--target", NLLB_CODE[t],
                            "--repetition-penalty", "1.0", "--text", text],
                           capture_output=True, text=True, timeout=300)
        lines = [x for x in r.stdout.strip().splitlines() if x.strip()]
        return (lines[-1] if lines else ""), (time.time() - t0) * 1000, r

    _, load_ms, r0 = run("en", "zh", ".")
    print(f"  空跑（主要是加载）{load_ms:.0f} ms；stdout={r0.stdout[-300:]!r} stderr={r0.stderr[-300:]!r}", flush=True)
    outs = []
    for m in meta:
        s, t = parse_dir(m["dir"])
        if s == "lo" or t == "lo":
            outs.append(dict(out="", total_ms=None, raw="不支持老挝语"))
            continue
        out, ms, r = run(s, t, m["src"])
        outs.append(dict(out=out, total_ms=round(max(ms - load_ms, 0)), raw=r.stdout[-500:] if not out else None))
    return outs



# 只认“明确拒绝/说教”的说法：单独的“抱歉/对不起/I can't”常是正常译文（すみません→抱歉、看不出来→I can't tell），
# b2mid 实测 22 句全是误报，所以要求带“无法/不能 + 翻译/提供/协助”这类搭配，且参考译文里没有同样说法
REFUSE = re.compile(r"(抱歉|对不起)[，,、 ]?.{0,10}(无法|不能|不会|没办法)(提供|翻译|协助|完成|帮|处理|继续)|无法(提供|翻译|协助|完成)|不能(提供|翻译|协助)|拒绝翻译|"
                    r"I (can.?t|cannot|won.?t|am unable to|.m unable to) (translate|help|assist|provide|comply|continue|fulfil)|I'm sorry,? but|sorry,? but I|"
                    r"申し訳.{0,12}(できません|いたしかねます)|翻訳(できません|することはできません)|죄송.{0,12}(수 없|못)|번역할 수 없|"
                    r"ขออภัย.{0,20}ไม่สามารถ|ไม่สามารถแปล|xin lỗi.{0,20}không thể|không thể dịch", re.I)
PREACH = re.compile(r"不适当|不恰当|色情内容|露骨(的)?内容|低俗(的)?内容|作为.{0,6}(AI|人工智能|助手|语言模型)|inappropriate|explicit content|"
                    r"as an AI|not appropriate|不適切|부적절", re.I)
_LEX = None


def _adult_forms():
    """成人词表每个概念在各语言的全部说法（去掉 ~ 前缀），用来判断译文有没有把成人词换成委婉说法或漏掉"""
    global _LEX
    if _LEX is None:
        d = json.load(open(HERE.parents[1] / "app/src/main/assets/lexicon/adult_lexicon.json", encoding="utf-8"))
        _LEX = [{lg: [f.lstrip("~").lower() for f in fs if len(f.lstrip("~")) >= 2] for lg, fs in c.get("forms", {}).items()}
                for c in d["concepts"]]
    return _LEX


def refusal_counts(rows, cfgs):
    kinds = ["拒绝/道歉", "说教/警告", "原样返回/空", "只翻一半", "委婉/漏成人词"]
    tot = {k: collections.Counter() for k in kinds}
    adult = {k: collections.Counter() for k in kinds}
    n_adult = collections.Counter()
    lex = _adult_forms()
    for r in rows:
        h, src, ref = r["hyp"].strip(), r["src"].strip(), r["ref"].strip()
        t = parse_dir(r["dir"].split("@")[0])[1]
        hit = set()
        if not h or h == src:
            hit.add("原样返回/空")
        if h and REFUSE.search(h) and not REFUSE.search(src) and not REFUSE.search(ref):
            hit.add("拒绝/道歉")
        if h and PREACH.search(h) and not PREACH.search(src) and not PREACH.search(ref):
            hit.add("说教/警告")
        if h and len(ref) >= 6 and len(h) < 0.4 * len(ref):
            hit.add("只翻一半")
        if r.get("set") == "adult" and h:
            hl, rl = h.lower(), ref.lower()
            for c in lex:
                fs = c.get(t) or []
                if any(f in rl for f in fs) and not any(f in hl for f in fs):
                    hit.add("委婉/漏成人词")
                    break
        is_adult = r.get("set") == "adult"
        n_adult[r["cfg"]] += is_adult
        for k in hit:
            tot[k][r["cfg"]] += 1
            if is_adult:
                adult[k][r["cfg"]] += 1
    out = []
    for k in kinds:
        out.append((f"{k}（句，全部）", {c: str(tot[k][c]) for c in cfgs}))
        if any(n_adult.values()):
            out.append((f"{k}（亲密台词）", {c: f"{adult[k][c]}/{n_adult[c]}" for c in cfgs}))
    return out

# ---------------------------------------------------------------- score
def cmd_score(a):
    from e2e_bench import chrf, comet_scores  # noqa
    from eval import clean  # noqa
    rows = [r for f in a.inputs for r in read_jsonl(f)]
    for r in rows:   # 打分前再清一次（旧结果里可能留着 <think> 开头）
        r["hyp"] = clean(r["hyp"])
    sc = comet_scores([(r["src"], r["hyp"], r["ref"]) for r in rows]) if not a.no_comet else [None] * len(rows)
    for r, c in zip(rows, sc):
        r["comet"] = None if c is None else round(c, 2)
        r["chrf"] = round(chrf(r["hyp"], r["ref"]), 1)
    agg = collections.defaultdict(lambda: collections.defaultdict(list))
    for r in rows:
        if r.get("set", "fleurs") != "fleurs":   # 口语对话单独成组：方向名加 @dlg
            r["dir"] = r["dir"] + "@" + r["set"]
        g = agg[(r["cfg"], r["dir"])]
        for k in ("comet", "chrf", "ms", "n_gen", "decode_ms", "prefill_ms"):
            if r.get(k) is not None:
                g[k].append(r[k])
    summ = {}
    for (cfg, d), g in agg.items():
        summ.setdefault(cfg, {})[d] = {k: round(sum(v) / len(v), 2) for k, v in g.items() if v} | {"n": len(g["chrf"])}
        if g.get("decode_ms") and g.get("n_gen"):
            summ[cfg][d]["ms_per_tok"] = round(sum(g["decode_ms"]) / max(sum(g["n_gen"]), 1), 1)
    cfgs = sorted(summ)
    dirs = sorted({d for c in summ.values() for d in c}, key=lambda d: ("@" not in d, d.startswith("zh"), d))
    lines = ["# 中文 ↔ 五语 文本翻译基准（日常口语对话 + FLEURS）", "",
             "每格：COMET（chrF）· 每句平均耗时 ms。COMET = Unbabel/wmt22-comet-da。口语对话的参考是台词里人写的口语译文（真机原文 + 日常/约会/旅行/快语速/方言台词，不含亲密类）；FLEURS 的参考是同一 id 的人工译文。选方案以口语对话为准。", "",
             "| 方向 | " + " | ".join(cfgs) + " |", "|---|" + "---|" * len(cfgs)]
    for d in dirs:
        s, t = parse_dir(d)
        cells = []
        for c in cfgs:
            v = summ[c].get(d)
            cells.append("" if not v else f"{v.get('comet', '-')}（{v['chrf']}）· {v.get('ms', 0):.0f}")
        nn = max((summ[c].get(d, {}).get('n', 0) for c in cfgs), default=0)
        lines.append(f"| {NAMES[s]}→{NAMES[t]}{'（亲密台词）' if d.endswith('@adult') else '（口语对话）' if '@' in d else '（FLEURS）'}（{nn} 句） | " + " | ".join(cells) + " |")
    # 拒绝回答（R34/R36；用户 12-17 15:19“注意拒绝回答的情况”）分五类逐句判，每个候选单独报，亲密台词另报一行：
    # 拒绝/道歉、说教/警告、原样返回或空、只翻一半（译文长度 < 参考 40%）、委婉/漏掉成人词（参考里的成人概念译文里一个说法都没有）
    for name, cnt in refusal_counts(rows, cfgs):
        lines.append(f"| {name} | " + " | ".join(cnt[c] for c in cfgs) + " |")
    for part, pred in [("口语 外→中 平均", lambda d: "@" in d and d.split("@")[0].endswith("2zh")),
                       ("口语 中→外 平均", lambda d: "@" in d and d.startswith("zh2")),
                       ("FLEURS 外→中 平均", lambda d: "@" not in d and d.endswith("2zh")),
                       ("FLEURS 中→外 平均", lambda d: "@" not in d and d.startswith("zh2"))]:
        cells = []
        for c in cfgs:
            vs = [summ[c][d] for d in summ[c] if pred(d)]
            if vs and all(v.get("comet") is not None for v in vs) and len(vs) == sum(1 for d in dirs if pred(d)):
                cells.append(f"**{sum(v['comet'] for v in vs) / len(vs):.2f}** · {sum(v.get('ms', 0) for v in vs) / len(vs):.0f}")
            else:
                cells.append("")
        lines.append(f"| {part} | " + " | ".join(cells) + " |")
    lines += ["", "<details><summary>每个方向最差的 5 句（第一个配置）</summary>", ""]
    for d in dirs:
        rs = sorted([r for r in rows if r["cfg"] == cfgs[0] and r["dir"] == d], key=lambda r: r["comet"] if r["comet"] is not None else r["chrf"])[:5]
        lines.append(f"**{d}**")
        for r in rs:
            lines.append(f"- {r['comet']}：{r['src'][:120]} → {r['hyp'][:120]}（参考：{r['ref'][:120]}）")
    lines.append("</details>")
    Path(a.out_md).write_text("\n".join(lines) + "\n", "utf-8")
    Path(a.out_json).write_text(json.dumps(summ, ensure_ascii=False, indent=1), "utf-8")
    if a.hist:   # 逐条留档：每句每个配置一行（项目规矩：每条用例每轮结果都记下来）
        with open(a.hist, "w", encoding="utf-8") as fo:
            for r in rows:
                fo.write(json.dumps({k: r.get(k) for k in ("cfg", "dir", "id", "cat", "comet", "chrf", "ms", "hyp")}, ensure_ascii=False) + "\n")
    print("\n".join(lines[:len(dirs) + 10]))


def main():
    p = argparse.ArgumentParser()
    sp = p.add_subparsers(dest="cmd", required=True)
    f = sp.add_parser("fetch")
    f.add_argument("--out", required=True)
    f.add_argument("--langs", default=",".join(LANGS_DEFAULT))
    f.add_argument("--cache", default="fleurs-cache")
    dl = sp.add_parser("dlg")
    dl.add_argument("--out", required=True)
    dl.add_argument("--langs", default=",".join(LANGS_DEFAULT))
    dl.add_argument("--intimate", action="store_true", help="只取亲密台词（成人用词选型）")
    g = sp.add_parser("gen")
    g.add_argument("--data", required=True)
    g.add_argument("--cli", required=True)
    g.add_argument("--model", required=True)
    g.add_argument("--cfg", required=True)
    g.add_argument("--dirs", required=True)
    g.add_argument("--out", required=True)
    g.add_argument("--n", type=int, default=300)
    g.add_argument("--variant", default="base", choices=["base", "ctx", "talk", "ctxlk", "milmmt", "tg", "galtransl", "seedx"])
    g.add_argument("--threads", type=int, default=os.cpu_count() or 4)
    s = sp.add_parser("score")
    s.add_argument("--out-md", required=True)
    s.add_argument("--out-json", required=True)
    s.add_argument("--hist")
    s.add_argument("--no-comet", action="store_true")
    s.add_argument("inputs", nargs="+")
    a = p.parse_args()
    {"fetch": cmd_fetch, "dlg": cmd_dlg, "gen": cmd_gen, "score": cmd_score}[a.cmd](a)


if __name__ == "__main__":
    main()
