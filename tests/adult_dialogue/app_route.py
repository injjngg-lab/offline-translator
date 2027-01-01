"""按 App 快速档（标准档）的真实路由翻译：该交给快速小模型（VoxNexus-MT-0.6B）的句子交给它，其余、或它翻不出来/没过自检的交给混元。
N1（用户 12-27 同意清单第七轮）：以前每次必过的翻译检查（普通对话回归、成人翻译回归、整链路语音、真实模型测试、速度留档）翻译都只用混元，
快速档的主力小模型退步了看不出来。这里照 OfflineTranslator.vnxEligible / vnxTranslate / vnxRun 写一份对照，给这几道检查共用。

规则（App 默认设置：标准档、没开“翻译优先速度”、没在草稿里）：
- 方向在 ModelCatalog.VNX_DIRECTIONS 里才交小模型（直接从 Kotlin 源码读，不另抄一份）；
- 成人语境的句子只有 VNX_ADULT_DIRECTIONS 的方向交小模型，用成人口语微调版（adult-r1）；普通句用原版；
- 小模型前：新词换占位符/译法（NewWords.mixPhFor）→ 英↔中专名换标准译法或占位符（ProperNames.mixFor）→ 口语数字改写（SpokenNumbers）
  → 英→外 普通句不认识的词换占位符（EnSound.oovMask）；中↔越泰日韩冷门专名换占位符（ProperNamesAsia.mixPhFor）；
- 小模型后：占位符换回（丢了：新词改直接换译法再翻一次，其余这句交混元）；译文不能用（unusable）或没过译文自检（OutputCheck，C4）→ 交混元；
  中→英普通句 daddy→dad（plainVnx）；新词原样抄进译文的换回词条译法（fixCopiedText）。
- D-002JP：ModelCatalog.PLAMO_DIRECTIONS（日→中）的普通句 App 改交日语专用小模型 PLaMo 3 Translate 0.8B（plamoTranslate）：给了它的模型
  （VnxRunner(plamo=…) 或环境变量 APP_PLAMO）就照样交它，没给时等于 App 没下载这个模型，照旧走小模型；
不做的（和 App 有差别的地方，在报告里写明）：小模型带前文（VnxContext，要按对话先后一句句翻，各检查各自决定要不要接）；
老挝语方向 App 用 MiLMMT，这里没给老挝模型时交混元。

用法（给别的脚本 import）：
    r = app_route.VnxRunner(cli, base_gguf, adult_gguf, threads)
    outs = r.translate([(text, src, tgt, adult), ...])   # 每条：译文，或 None（App 这句会交混元）
    app_route.eligible(src, tgt, adult) → 这句 App 会不会先交小模型
"""
import json
import os
import re
import subprocess
import sys
import tempfile
import time
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(ROOT / "tests/bench"))
sys.path.insert(0, str(HERE))   # 放最前：tests/bench 里也有个 prompts.py，这里要的是 tests/adult_dialogue/prompts.py
import prompts  # noqa: E402  （prompts 把 tests/bench 加进 sys.path）
import new_words  # noqa: E402
import proper_names  # noqa: E402
import spoken_numbers  # noqa: E402
import en_sound  # noqa: E402
import output_check  # noqa: E402
import scene_terms  # noqa: E402
import ja_plain  # noqa: E402

CATALOG = ROOT / "app/src/main/java/com/offlinetranslator/app/model/ModelCatalog.kt"


def _kt_set(name):
    m = re.search(r"val " + name + r" = setOf\(([^)]*)\)", CATALOG.read_text(encoding="utf-8"))
    if not m:
        raise SystemExit(f"ModelCatalog.kt 里找不到 {name}")
    return set(re.findall(r'"([a-z]{2}-[a-z]{2})"', m.group(1)))


VNX_DIRECTIONS = _kt_set("VNX_DIRECTIONS")
VNX_ADULT_DIRECTIONS = _kt_set("VNX_ADULT_DIRECTIONS")
PLAMO_DIRECTIONS = _kt_set("PLAMO_DIRECTIONS")   # D-002JP：这些方向的普通句改由日语专用小模型（PLaMo 3 Translate 0.8B）翻


PHRASES = ROOT / "app/src/main/assets/phrases/phrases.json"
_PHRASE_IDX = None


def phrase_norm(s):
    """App Phrasebook.norm：小写，只留字母、数字、附加符号（泰文元音、越南语声调要留着）"""
    import unicodedata
    return "".join(ch for ch in s.lower() if unicodedata.category(ch)[0] in "LM" or unicodedata.category(ch) == "Nd")


def phrase_exact(text, src, tgt, adult):
    """App Phrasebook.exact（12-31）：和常用句一字不差（不计标点、空格、大小写）就用常用句的人工译文；亲密场景的句子只在成人语境用"""
    global _PHRASE_IDX
    if _PHRASE_IDX is None:
        _PHRASE_IDX = {}
        for c in json.loads(PHRASES.read_text(encoding="utf-8"))["categories"]:
            for p in c["items"]:
                for lang, t in p.items():
                    if lang.startswith("_") or "@" in lang:   # _id 编号、th@f 女性说话人版不当原文查
                        continue
                    k = f"{lang}:{phrase_norm(t)}"
                    if t.strip() and k not in _PHRASE_IDX:
                        _PHRASE_IDX[k] = (p, bool(c.get("adult")))
    key = phrase_norm(text)
    hit = _PHRASE_IDX.get(f"{src}:{key}") if key else None
    if not hit or (hit[1] and not adult):
        return None
    return (hit[0].get(tgt) or "").strip() or None


def eligible(src, tgt, adult):
    """App vnxEligible（标准档默认设置）：这句先交小模型吗"""
    d = f"{src}-{tgt}"
    if d not in VNX_DIRECTIONS:
        return False
    return not adult or d in VNX_ADULT_DIRECTIONS


class VnxRunner:
    """voxnexus-mt-cli（tests/host/vnx 的 vnx_ext 编出来的）一批一批地翻；base = 原版（普通句），adult = 成人口语微调版"""

    def __init__(self, cli, base, adult=None, threads=4, plamo=None):
        """plamo = (mt_cli 路径, PLaMo 的 gguf)：给了就照 App 把 PLAMO_DIRECTIONS 的普通句交给它；不给时也认环境变量 APP_PLAMO="mt_cli路径:gguf路径"
        （各检查脚本不用逐个加参数）。都没有 = App 里这个模型没下载的情形，照旧走 VoxNexus。"""
        self.cli, self.base, self.adult, self.threads = cli, base, adult or base, int(threads)
        self.calls = 0
        env = os.environ.get("APP_PLAMO", "")
        self.plamo = plamo or (tuple(env.split(":", 1)) if ":" in env else None)
        self.plamo_calls = 0

    def _run(self, gguf, s, t, lines):
        """lines：要翻的原文（已做完前处理）；返回同样多条译文和每句毫秒数"""
        if not lines:
            return [], 0.0
        with tempfile.NamedTemporaryFile("w", suffix=".txt", delete=False, encoding="utf-8") as f:
            f.write("\n".join(x.replace("\n", " ") for x in lines) + "\n")
            tmp = f.name
        t0 = time.time()
        p = subprocess.run([self.cli, "-m", gguf, "-s", s, "-t", t, "-f", tmp, "--output-nul", "-th", str(self.threads), "-tb", str(self.threads)],
                           capture_output=True, text=True, errors="replace")
        Path(tmp).unlink(missing_ok=True)
        o = p.stdout.split("\0")[:len(lines)]
        if len(o) != len(lines):
            raise SystemExit(f"小模型输出条数不对 {s}->{t}：{len(o)}/{len(lines)}\n{p.stderr[-2000:]}")
        self.calls += len(lines)
        return [y.strip() for y in o], (time.time() - t0) * 1000 / len(lines)

    def translate(self, items):
        """items：[(原文, 源语言, 目标语言, 是否成人语境)] → [(译文或 None, 毫秒)]。None = App 这句交混元（不在路由里、翻不出来、没过自检）"""
        out = [(None, 0.0)] * len(items)
        groups = {}
        for i, (x, s, t, adult) in enumerate(items):
            ph = phrase_exact(x, s, t, adult)
            if ph:   # App phraseHit：常用句一字不差，不交模型
                out[i] = (ph, 0.0)
                continue
            if eligible(s, t, adult):
                groups.setdefault((s, t, bool(adult)), []).append(i)
        for (s, t, adult), idx in groups.items():
            if self.plamo and not adult and f"{s}-{t}" in PLAMO_DIRECTIONS:
                for i, y, ms in zip(idx, *self._plamo_group([items[i][0] for i in idx], s, t)):
                    out[i] = (y, ms)
                continue
            gguf = self.adult if adult else self.base
            for i, y, ms in zip(idx, *self._group(gguf, [items[i][0] for i in idx], s, t, adult)):
                out[i] = (y, ms)
        return out

    def _plamo_group(self, texts, s, t, histories=None):
        """App plamoTranslate：模型卡格式（术语表原生给，histories[k] = 这句的前文 [(原文, 译文)]，不给就不带）→ 清开头残片 → 不能用/没过自检的交混元。
        关西话不先换标准说法。mt_cli 一行一个提示词，贪心解码。"""
        cli, gguf = self.plamo
        ps = [prompts.plamo_prompt(x, s, t, False, history=(histories[k] if histories else ())) for k, x in enumerate(texts)]
        t0 = time.time()
        p = subprocess.run([cli, gguf, str(self.threads)], input="\n".join(x.replace("\n", "\\n") for x in ps) + "\n",
                           capture_output=True, text=True, errors="replace", env=dict(os.environ, MT_TEMP="0"))
        raws = [json.loads(l)["out"] for l in p.stdout.splitlines() if l.startswith('{"out"')]
        if len(raws) != len(texts):
            raise SystemExit(f"日语专用模型输出条数不对 {s}->{t}：{len(raws)}/{len(texts)}\n{p.stderr[-2000:]}")
        self.plamo_calls += len(texts)
        ms = (time.time() - t0) * 1000 / len(texts)
        res = []
        for src, raw in zip(texts, raws):
            y = prompts.plamo_clean(raw)
            res.append(None if prompts.unusable(y, src) or output_check.check(y, src, s, t) else new_words.fix_copied(y, src, s, t))
        return res, [ms] * len(texts)

    def _prep(self, text, s, t, adult, nw_text=None):
        """vnxTranslate + vnxRun 的前处理：返回 (送进模型的文字, 换回用的东西)"""
        if nw_text is None:
            words, nw = new_words.shared().mix_ph(text, s, t) if prompts.MIX_FOR_VNX else (text, [])
        else:
            words, nw = nw_text, []
        if "en" in (s, t):
            named, inserted = prompts.vnx_names_in(words, s, t, len(nw))
            inp = spoken_numbers.normalize(named, s)
            masked, pairs = en_sound.oov_mask(inp, new_words.en_keep()) if s == "en" and not adult and t != "en" else (inp, [])
            return masked, dict(kind="en", nw=nw, inserted=inserted, inp=inp, pairs=pairs)
        ph_text, names = prompts.names_asia_ph(words, s, t, len(nw)) if prompts.NAMES_ASIA_VNX else (words, [])
        return spoken_numbers.normalize(ph_text, s), dict(kind="asia", nw=nw, ins=nw + names, words=words)

    def _post(self, raw, info, s, t):
        """vnxRun 的后处理（不含再翻）：返回 (译文, 要不要用 info 里的另一份原文再翻一次)；译文 None = 翻不出来"""
        if info["kind"] == "en":
            if raw and info["pairs"]:
                if all(ph in raw for ph, _ in info["pairs"]):
                    raw = en_sound.oov_restore(raw, info["pairs"])
                else:
                    return None, "unmasked"
            if raw and info["nw"]:
                raw = prompts.names_asia_fix(raw, info["nw"], t)
            return (proper_names.fix_output(raw, info["inserted"], s, t) if raw is not None else None), None
        if not info["ins"]:
            return raw, None
        fixed = prompts.names_asia_fix(raw, info["ins"], t)
        if fixed is not None:
            return fixed, None
        return None, (None if info["nw"] else "names_mixed")

    def _group(self, gguf, texts, s, t, adult, orig=None, retry=False):
        """orig：送进来的是场景术语已写进原文的再翻（N1），自检和换回都按原句；retry=True 时只返回自检后的译文、不做最后的换回
        （原来叫 raw，和下面循环里的 raw 撞名，循环后总是真 → 普通句也提前返回、漏了 vnx_plain / fix_copied，12-27 查出）"""
        n = len(texts)
        if s == "ja" and not adult:   # D-001JP：关西话先换成标准说法再翻（App: vnxTranslate 开头的 JaPlain.plain）
            texts = [ja_plain.plain(x) for x in texts]
        orig = orig or texts
        preps = [self._prep(x, s, t, adult) for x in texts]
        raws, ms = self._run(gguf, s, t, [p[0] for p in preps])
        outs, redo = [None] * n, {}
        for k, (raw, (_, info)) in enumerate(zip(raws, preps)):
            y, again = self._post(raw, info, s, t)
            if again == "unmasked":     # 生词占位符被弄丢：不换生词再翻一次（App vnxRun 同）
                redo[k] = (info["inp"], info)
            elif again == "names_mixed":   # 中↔越泰日韩专名占位符丢了：直接换译法再翻（ProperNamesAsia.mixFor）
                redo[k] = (spoken_numbers.normalize(prompts.names_asia(info["words"], s, t), s), None)
            else:
                outs[k] = y
        if redo:
            ks = list(redo)
            raws2, ms2 = self._run(gguf, s, t, [redo[k][0] for k in ks])
            for k, raw in zip(ks, raws2):
                info = redo[k][1]
                if info is None:
                    outs[k] = raw
                else:
                    if raw and info["nw"]:
                        raw = prompts.names_asia_fix(raw, info["nw"], t)
                    outs[k] = proper_names.fix_output(raw, info["inserted"], s, t) if raw is not None else None
            ms += ms2 * len(ks) / n
        # 新词占位符丢了：用直接换译法（或普通说法）的原文从头再走一遍（App vnxTranslate 的 phLost）
        lost = [k for k in range(n) if outs[k] is None and preps[k][1]["nw"]]
        if lost:
            preps2 = {k: self._prep(texts[k], s, t, adult, nw_text=new_words.shared()._mix_pl(texts[k], s, t, False, None)) for k in lost}
            raws3, ms3 = self._run(gguf, s, t, [preps2[k][0] for k in lost])
            for k, raw in zip(lost, raws3):
                y, again = self._post(raw, preps2[k][1], s, t)
                outs[k] = y if again is None else None
            ms += ms3 * len(lost) / n
        res = []
        for k, y in enumerate(outs):
            src = orig[k]
            if y is None or prompts.unusable(y, src) or output_check.check(y, src, s, t):
                res.append(None)   # App：这句交混元（C4 自检没过也一样）
                continue
            res.append(y)
        # N1：命中的场景术语（机场 gate→登机口）译文里没有 → 术语直接写进原文再翻一次；还没有 → 交混元（App vnxTranslate 同）
        miss = [k for k in range(n) if res[k] is not None and scene_terms.missing(res[k], orig[k], s, t)]
        if miss and texts is orig:
            again, ms4 = self._group(gguf, [scene_terms.mix(orig[k], s, t) for k in miss], s, t, adult, orig=[orig[k] for k in miss], retry=True)
            for k, y in zip(miss, again):
                res[k] = y if y is not None and not scene_terms.missing(y, orig[k], s, t) else None
            ms += ms4[0] * len(miss) / n
        elif miss:
            for k in miss:
                res[k] = None
        if retry:
            return res, [ms] * n
        res = [None if y is None else new_words.fix_copied(prompts.vnx_plain(y, s, t, adult, orig[k]), orig[k], s, t) for k, y in enumerate(res)]
        return res, [ms] * n


def finish(out, tgt, src=None):
    """App ZhOut.finish：中文译文里的数字统一成阿拉伯数字（R87）；中文、日文译文半角标点换全角（D-001JP，CjkPunct）；
    给了原文 src 时，原文句末有句号问号、译文丢了的补上（EndPunct）"""
    import cjk_punct
    if src is not None:
        import end_punct
        out = end_punct.fix(src, out, tgt)
    if tgt != "zh":
        return cjk_punct.fix(out, tgt)
    import zh_numbers
    return cjk_punct.fix(zh_numbers.normalize(out), tgt)
