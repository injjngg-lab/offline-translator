#!/usr/bin/env python3
"""把解开的诊断包整理成一页报告（R71，D-001G）：设备与版本、闪退、每句话（方向/听到的/原文/译文/耗时/模型）、
各方向识别与翻译耗时中位数和慢的那 10%、出错、联网失败、模型切换。
R71 第三批（D-003G）：收音时间线（每秒放大前音量/放大倍数/说话检测）、切段原因分布、段间空白表、漏听疑点、
连续原始录音清单；每秒明细另写 timeline.tsv（在解开的目录里）。
R115：用户标的问题句、收音环境、手机状态（发热/电量/内存/降速）、切口上按时刻留字、放大后的整场录音；
识别原样（字@秒）、草稿每一拍文字、送进翻译模型的原样内容按时间顺序另写 trace.txt。

用法：python3 tests/tools/diag_report.py 解开的目录 [> report.md]
"""
import json
import os
import statistics
import sys
import time
from collections import Counter, defaultdict


def pct(xs, q):
    xs = sorted(xs)
    if not xs:
        return None
    return xs[min(len(xs) - 1, int(round(q * (len(xs) - 1))))]


def fmt_t(ms):
    return time.strftime("%m-%d %H:%M:%S", time.localtime(ms / 1000))


def load_journal(d):
    out = []
    p = os.path.join(d, "journal.jsonl")
    if os.path.exists(p):
        for line in open(p, encoding="utf-8"):
            line = line.strip()
            if line:
                try:
                    out.append(json.loads(line))
                except ValueError:
                    pass
    return out


CUT_NAMES = {"pause": "停顿切", "hard": "25 秒硬切", "long": "长段先切", "force": "连着说太久先切", "rest": "先切后剩下的",
             "stop": "停止收音/松手", "energy": "音量兜底开段", "smart": "打分选切点"}


def capture_sections(d, j):
    """收音诊断几节（没有 vad/cut 行的旧包返回空）"""
    vads = [e for e in j if e.get("kind") == "vad"]
    cuts = [e for e in j if e.get("kind") == "cut"]
    mics = [e for e in j if e.get("kind") == "mic"]
    if not vads and not cuts:
        return []
    L = []
    sessions = defaultdict(lambda: {"vad": [], "cut": [], "end": None})
    for e in vads:
        sessions[e.get("micWall")]["vad"].append(e)
    for e in cuts:
        sessions[e.get("micWall")]["cut"].append(e)
    for e in mics:
        if not e.get("on"):
            sessions[e.get("micWall")]["end"] = e.get("micMs")
    cnt = Counter(e.get("cut") for e in cuts)
    L.append("## 切段原因分布\n")
    L.append("、".join(f"{CUT_NAMES.get(k, k)} {v}" for k, v in cnt.most_common()) + "\n")
    rows = []
    gaps_out = []
    suspects = []
    # 整场都很小声时“比底噪响 10 dB”认不出漏段（12-29 92d7847 中文包：认出的说话只比没人说处响 2～3 dB，
    # 95–101 秒约 6 秒的话没开段也没标出来）：放大顶格、空白里有和已认出的最小声说话差不多响的秒数，另列“太小声没法判断”
    faint_gaps = []
    for wall, ss in sorted(sessions.items(), key=lambda kv: kv[0] or 0):
        vv = sorted(ss["vad"], key=lambda e: e.get("micMs", 0))
        cc = sorted(ss["cut"], key=lambda e: e.get("segStartMs", 0))
        floor = pct([e.get("rawDb", -120) for e in vv if not e.get("paused")], 0.1) if vv else None
        heard_db = [e.get("rawDb") for e in vv if not e.get("paused") and (e.get("speech") or 0) >= 0.5 and e.get("rawDb") is not None]
        faint_speech = pct(heard_db, 0.1) if len(heard_db) >= 10 else None
        for e in vv:
            rows.append((wall, e.get("micMs", 0), e.get("rawDb"), e.get("rawMaxDb"), e.get("gainMin"), e.get("gainMax"),
                         e.get("speech"), e.get("early"), e.get("paused")))
        # 段间空白：上一段结束到下一段开始（开麦到第一段、最后一段到关麦也算）
        bounds = [(0, 0)] + [(c.get("segStartMs", 0), c.get("segEndMs", 0)) for c in cc]
        end = ss["end"] if ss["end"] is not None else (vv[-1].get("micMs", 0) + 1000 if vv else 0)
        bounds.append((end, end))
        prev_end = 0
        for (s0, e0) in bounds[1:]:
            gap = s0 - prev_end
            if gap >= 1500:
                inside = [e for e in vv if prev_end <= e.get("micMs", 0) < s0]
                act = [e for e in inside if not e.get("paused")]
                loud = [e for e in act if floor is not None and e.get("rawDb", -120) >= floor + 10]
                sp = max([e.get("speech") or 0 for e in act], default=0)
                ea = max([e.get("early") or 0 for e in act], default=0)
                g = [e.get("gainMin") for e in act if e.get("gainMin") is not None] + [e.get("gainMax") for e in act if e.get("gainMax") is not None]
                row = (fmt_t(wall) if wall else "?", prev_end / 1000, s0 / 1000, gap / 1000,
                       max([e.get("rawMaxDb", -120) for e in act], default=None), len(loud), sp, ea,
                       f"{min(g):g}–{max(g):g}" if g else "—", sum(1 for e in inside if e.get("paused")))
                gaps_out.append(row)
                if len(loud) >= 2 and not (sp == 0 and ea == 0 and len(loud) < 3):
                    suspects.append(row)
                elif gap >= 3000 and faint_speech is not None and g and max(g) >= 32:
                    like = sum(1 for e in act if e.get("rawDb", -120) >= faint_speech - 3)
                    if like >= 3:
                        faint_gaps.append(row + (like, faint_speech))
            prev_end = max(prev_end, e0)
    # 同一段声音交出两次：同一次开麦里，后一段的开始早于前一段的结束（重叠 ≥1.5 秒；每段往前补的最多 1 秒不算）
    overlaps = []
    for wall, ss in sessions.items():
        cc = sorted(ss["cut"], key=lambda e: (e.get("segStartMs", 0), e.get("segEndMs", 0)))
        for a, b in zip(cc, cc[1:]):
            ov = min(a.get("segEndMs", 0), b.get("segEndMs", 0)) - b.get("segStartMs", 0)
            if ov >= 1500:
                overlaps.append((fmt_t(wall) if wall else "?", a, b, ov))
    L.append("## 起止重叠的段（同一段声音交出两次）\n")
    if overlaps:
        L.append(f"共 {len(overlaps)} 处，重叠合计 {sum(o[3] for o in overlaps) / 1000:.1f} 秒\n")
        L.append("| 开麦 | 前一段（秒） | 原因 | 后一段（秒） | 原因 | 重叠（秒） |\n|---|---|---|---|---|---|")
        for w, a, b, ov in overlaps:
            L.append(f"| {w} | {a.get('segStartMs', 0) / 1000:.1f}–{a.get('segEndMs', 0) / 1000:.1f} | {CUT_NAMES.get(a.get('cut'), a.get('cut'))} | "
                     f"{b.get('segStartMs', 0) / 1000:.1f}–{b.get('segEndMs', 0) / 1000:.1f} | {CUT_NAMES.get(b.get('cut'), b.get('cut'))} | {ov / 1000:.1f} |")
    else:
        L.append("- 没有")
    L.append("")
    drops = [e for e in j if e.get("kind") in ("drop", "unclear")]
    if drops:
        L.append("## 被丢掉的段（太短 / 回声 / 没听清）\n")
        for e in drops:
            why = {"short": "太短", "echo": "当成朗读回声"}.get(e.get("why"), "没听清") if e.get("kind") == "drop" else "没听清"
            L.append(f"- {fmt_t(e['t'])} {why}" + (f"，听到“{e['heard']}”" if e.get("heard") else "") +
                     (f"，{e.get('audioSec') or e.get('sec'):.1f} 秒" if (e.get('audioSec') or e.get('sec')) else "") +
                     (f"，录音 audio/{e['audio']}" if e.get("audio") else ""))
        L.append("")
    drafts = [e for e in j if e.get("kind") == "draft"]
    if drafts:
        asr = [e["ms"] for e in drafts if e.get("stage") == "asr" and isinstance(e.get("ms"), (int, float))]
        mt = [e["ms"] for e in drafts if e.get("stage") == "mt" and isinstance(e.get("ms"), (int, float))]
        L.append("## 边说边出草稿（逐拍）\n")
        L.append(f"草稿上屏 {len(drafts)} 次；识别每拍 中位 {int(statistics.median(asr)) if asr else '—'} / 慢 10% {int(pct(asr, 0.9)) if asr else '—'} ms；"
                 f"译文每拍 中位 {int(statistics.median(mt)) if mt else '—'} / 慢 10% {int(pct(mt, 0.9)) if mt else '—'} ms\n")
    skips = [e for e in j if e.get("kind") == "draft_skip"]
    vads = [e for e in j if e.get("kind") == "vad"]
    beats = sum(e.get("beats") or 0 for e in vads)
    held = sum(1 for e in vads if (e.get("draftHeld") or 0) >= 0.5)
    if skips or beats or held:
        if not drafts:
            L.append("## 边说边出草稿（逐拍）\n")
        names = {"accurateBusy": "准确版在忙（排队/识别中）", "draftBusy": "上一拍草稿还没做完", "closed": "收音已停"}
        cnt = defaultdict(int)
        for e in skips:
            cnt[e.get("why")] += 1
        L.append(f"收音交出草稿拍 {beats} 拍，其中没做的 {len(skips)} 拍：" +
                 ("，".join(f"{names.get(k, k)} {v}" for k, v in sorted(cnt.items(), key=lambda x: -x[1])) or "无") +
                 f"；正式那路在说、提前那路没在说所以没攒拍的秒数 {held}\n")
    ff = [(e.get("draftFirstMs"), e.get("draftFirstFromSpeechMs")) for e in j if e.get("kind") == "turn"]
    a = [x for x, _ in ff if isinstance(x, (int, float))]
    # 旧版（b62bc61 及以前）连续说话被切开的段会把开口算到好几段以前，数大得离谱：开口比段起点早 0.5 秒以上的不算
    b = [y for x, y in ff if isinstance(y, (int, float)) and not (isinstance(x, (int, float)) and y - x > 500)]
    cont = sum(1 for x, y in ff if isinstance(x, (int, float))) - len(b)
    if a or b:
        L.append(f"草稿首次上屏：从这段起点算 中位 {int(statistics.median(a)) if a else '—'} ms；从开口算 中位 {int(statistics.median(b)) if b else '—'} ms（{len(b)} 段；另有 {max(cont, 0)} 段是没停顿被切开的，没有开口时刻，只算进前者）\n")
    snr = [e for e in j if e.get("kind") == "cut" and isinstance(e.get("snrBandDb"), (int, float))]
    if snr:
        xs = [e["snrBandDb"] for e in snr]
        L.append("## 放大前人声频段信噪比（每段）\n")
        L.append(f"{len(xs)} 段：中位 {statistics.median(xs):.1f} dB，最低 10% {pct(xs, 0.1):.1f} dB；低于 10 dB 的 {sum(1 for x in xs if x < 10)} 段（核对吵时换模型用）\n")
    if gaps_out:
        L.append("## 段间空白（≥1.5 秒）\n")
        L.append("比底噪响 10 dB 以上的秒数多、而说话检测没开段的，就是可能漏听的地方；可以对照 raw/ 里同一时刻的连续录音听。\n")
        L.append("| 开麦 | 从（秒） | 到（秒） | 空白（秒） | 最响 dB | 响的秒数 | 检测最大 | 提前那路最大 | 放大倍数 | 朗读暂停秒数 |\n|---|---|---|---|---|---|---|---|---|---|")
        for r in gaps_out:
            L.append("| " + " | ".join("—" if x is None else (f"{x:.1f}" if isinstance(x, float) else str(x)) for x in r) + " |")
        L.append("")
    L.append("## 漏听疑点\n")
    if suspects:
        for r in suspects:
            L.append(f"- 开麦 {r[0]} 的第 {r[1]:.1f}–{r[2]:.1f} 秒：{r[5]} 秒比底噪响 10 dB 以上（最响 {r[4]} dB），检测最大 {r[6]}、提前那路 {r[7]}，放大 {r[8]}，没有切出段")
    elif not faint_gaps:
        L.append("- 没发现（空白期间没有明显比底噪响的声音）")
    for r in faint_gaps:
        L.append(f"- 开麦 {r[0]} 的第 {r[1]:.1f}–{r[2]:.1f} 秒（{r[3]:.1f} 秒）：**太小声没法判断**。放大已到 {r[8]}，"
                 f"其中 {r[10]} 秒和别处认出来的最小声说话（约 {r[11]:.0f} dB）差不多响，检测最大 {r[6]}；请对照 raw/ 同一时刻听，或用别的模型再认")
    L.append("")
    if rows:
        tsv = os.path.join(d, "timeline.tsv")
        with open(tsv, "w", encoding="utf-8") as f:
            f.write("开麦时刻\t秒\t放大前dB\t放大前最响dB\t倍数最小\t倍数最大\t检测在说比例\t提前那路比例\t朗读暂停比例\n")
            for r in rows:
                f.write("\t".join("" if x is None else str(x) for x in (fmt_t(r[0]) if r[0] else "?", r[1] / 1000) + r[2:]) + "\n")
        L.append("## 放大倍数与说话检测时间线（每 5 秒一行，每秒明细见 timeline.tsv）\n")
        L.append("| 开麦 | 秒 | 放大前 dB | 最响 dB | 倍数 | 检测在说 | 提前那路 | 朗读暂停 |\n|---|---|---|---|---|---|---|---|")
        bucket = defaultdict(list)
        for r in rows:
            bucket[(r[0], int(r[1] // 5000))].append(r)
        for (wall, b), rs in sorted(bucket.items(), key=lambda kv: (kv[0][0] or 0, kv[0][1])):
            def avg(i):
                xs = [x[i] for x in rs if isinstance(x[i], (int, float))]
                return f"{sum(xs) / len(xs):.2f}" if xs else "—"
            gmin = min([x[4] for x in rs if x[4] is not None], default=None)
            gmax = max([x[5] for x in rs if x[5] is not None], default=None)
            mx = max([x[3] for x in rs if x[3] is not None], default=None)
            L.append(f"| {fmt_t(wall) if wall else '?'} | {b * 5}–{b * 5 + 5} | {avg(2)} | {mx} | {gmin}–{gmax} | {avg(6)} | {avg(7)} | {avg(8)} |")
        L.append("")
    rd = os.path.join(d, "raw")
    if os.path.isdir(rd):
        fs = sorted(n for n in os.listdir(rd) if n.endswith(".m4a"))
        if fs:
            L.append("## 连续原始录音（放大前）\n")
            for n in fs:
                try:
                    a, b = n[4:-4].split("-")[:2]
                    L.append(f"- raw/{n}：开麦 {fmt_t(int(a))} 后第 {int(b) / 1000:.0f} 秒起")
                except ValueError:
                    L.append(f"- raw/{n}")
            L.append("")
    return L


def settings_diff(d):
    """和同一输出目录里按名字排在前面的上一包比 settings.json，列出不同的项"""
    cur = os.path.join(d, "settings.json")
    parent, me = os.path.split(os.path.normpath(d))
    if not os.path.exists(cur) or not os.path.isdir(parent):
        return []
    olds = sorted(n for n in os.listdir(parent) if n < me and os.path.exists(os.path.join(parent, n, "settings.json")))
    if not olds:
        return []
    try:
        a = json.load(open(os.path.join(parent, olds[-1], "settings.json"), encoding="utf-8"))
        b = json.load(open(cur, encoding="utf-8"))
    except Exception:  # noqa: BLE001
        return []
    out = [f"- {k}：{a.get(k, '（没有）')} → {b.get(k, '（没有）')}" for k in sorted(set(a) | set(b)) if a.get(k) != b.get(k)]
    return [f"上一包 {olds[-1]}"] + out if out else []


def bad_case(e, i):
    """把一条“这句译错了”转成回归集用例（tests/general 的写法；参考译文要人或大模型补上）"""
    return {"id": f"user-marked-{e.get('t', 0)}-{i}", "scene": "user-marked", "src_lang": e.get("from"), "tgt_lang": e.get("to"),
            "src": e.get("src", ""), "bad_output": e.get("dst", ""), "mt_model": e.get("mtModel"), "asr_model": e.get("asrModel"),
            "tier": e.get("tier")}
def selftest_section(r) -> str:
    o = r.get("result", {})
    L = [f"## 一键真机自测（{r.get('pair')} {r.get('tier')}，{r.get('when')}，App {r.get('app')}）\n"]
    idle, talk = o.get("idle", {}), o.get("talk", {})
    L.append("| | 每分钟处理器秒 | 电池电流 mA | 充电中 |\n|---|---|---|---|")
    L.append(f"| 空闲 20 秒 | {idle.get('cpu_s_per_min')} | {idle.get('battery_mA_avg')} | {idle.get('charging')} |")
    L.append(f"| 对话 {talk.get('turns')} 句 | {talk.get('cpu_s_per_min')} | {talk.get('battery_mA_avg')} | {talk.get('charging')} |\n")
    L.append(f"译完 {o.get('sentences_done')} 句；电池温度 {o.get('battery_temp_c')}；发热档 {o.get('thermal_status')}；内存 {o.get('pss_mb')} MB；线程 {o.get('threads')}；快速翻译运算库 {o.get('mt_fast_lib')}\n")
    st = o.get("stages", {})
    if st:
        L.append("| 环节 | 次数 | 平均毫秒 |\n|---|---|---|")
        for k, v in sorted(st.items(), key=lambda kv: -kv[1].get("calls", 0) * kv[1].get("avg_ms", 0)):
            L.append(f"| {k} | {v.get('calls')} | {v.get('avg_ms')} |")
        L.append("")
    sw = o.get("asr_threads", [])
    if sw:   # 发热下一批第 1 条：正式识别各线程数一次多久、花多少处理器时间
        L.append("识别线程数实测（同一段内置录音，每次平均）：\n\n| 语言 | 模型 | 线程 | 现在默认 | 每次毫秒 | 处理器毫秒 | 录音秒 |\n|---|---|---|---|---|---|---|")
        for t in sw:
            L.append(f"| {t.get('lang')} | {t.get('model')} | {t.get('threads')} | {t.get('default')} | {t.get('ms')} | {t.get('cpu_ms')} | {round(t.get('audio_s', 0), 1)} |")
        L.append("")
    ms = o.get("mic_sources", [])
    if ms:   # 12-29：几种收音源轮流录扬声器放的同一段内置录音
        L.append("收音源对比（扬声器放同一段内置录音，dBFS，越接近 0 越响；信噪比=人声比底噪高多少）：\n\n| 收音源 | 人声 | 峰值 | 底噪 | 信噪比 | 麦克风 | 媒体音量 | 出错 |\n|---|---|---|---|---|---|---|---|")
        for m in ms:
            L.append(f"| {m.get('source', '')} | {m.get('speech_db', '')} | {m.get('peak_db', '')} | {m.get('noise_db', '')} | {m.get('snr_db', '')} | {m.get('device', '')} | {m.get('music_volume', '')}/{m.get('music_volume_max', '')} | {m.get('error', '')} |")
        L.append("")
    tm = o.get("sentence_timings", [])
    if tm:
        L.append("每句耗时行：\n```\n" + "\n".join(f"{t.get('from')}→{t.get('to')} {t.get('model')} {t.get('timing')}" for t in tm) + "\n```\n")
    return "\n".join(L)


FLAG_NAMES = {"asr": "识别错了", "mt": "翻译错了", "missed": "漏了话", "slow": "太慢了"}
THERMAL = {0: "正常", 1: "微热", 2: "中等", 3: "严重", 4: "很严重", 5: "紧急", 6: "要关机"}
MIC_NAMES = {"builtin_mic": "手机自带麦克风", "wired_headset": "有线耳机", "usb": "USB 设备", "bluetooth_sco": "蓝牙耳机（通话那路）",
             "bluetooth_a2dp": "蓝牙（音乐那路）", "ble_headset": "低功耗蓝牙耳机"}


def throttled(policies) -> bool:
    """处理器记录 `现在/系统允许的上限/硬件上限`（MHz，每组核一段）：允许的上限低于硬件上限就是被降速（和 App 的 DiagSys.throttled 一致）"""
    for p in (policies or "").split():
        x = p.split("/")
        if len(x) == 3 and x[1].isdigit() and x[2].isdigit() and int(x[1]) < int(x[2]):
            return True
    return False


def flag_section(j) -> list:
    """用户长按标的“这句有问题”（R115）：放在报告最前面，分析先看这些句子"""
    flags = [e for e in j if e.get("kind") == "flag"]
    if not flags:
        return []
    L = ["## 用户标了有问题的句子（先看这些）\n"]
    for e in flags:
        L.append(f"- {fmt_t(e['t'])} **{FLAG_NAMES.get(e.get('type'), e.get('type'))}**（{e.get('from')}→{e.get('to')}，句子编号 {e.get('msg')}）  \n"
                 f"  原文：{e.get('src', '')}  \n  译文：{e.get('dst', '')}")
    L.append("")
    return L


def trace_sections(d, j) -> list:
    """R115 新增数据：收音环境、手机状态、切口上按时刻留字、放大后的整场录音；识别原样和送翻译的全文另写 trace.txt"""
    L = []
    envs = [e for e in j if e.get("kind") == "env"]
    if envs:
        L.append("## 收音环境\n")
        for e in envs:
            mic = MIC_NAMES.get(e.get("mic"), e.get("mic") or "没读到")
            fx = e.get("effects")
            L.append(f"- {fmt_t(e['t'])} 麦克风：{mic}{'（' + str(e['micAddress']) + '）' if e.get('micAddress') else ''}；"
                     f"系统加在这路录音上的处理：{'没有' if fx == 'none' else fx if fx else '没读到'}"
                     f"（手机支持 降噪 {e.get('nsAvailable')}／自动音量 {e.get('agcAvailable')}／回声消除 {e.get('aecAvailable')}）；"
                     f"连着的输入设备：{e.get('inputs')}；输出设备：{e.get('outputs')}；蓝牙通话那路开着：{e.get('scoOn')}；"
                     f"别的应用也在录音：{e.get('otherRecorders')}；被系统静音：{e.get('silenced')}；当时在放音乐：{e.get('musicActive')}")
        L.append("")
    sys_rows = [e for e in j if e.get("kind") == "sys"]
    if sys_rows:
        hot = [e for e in sys_rows if (e.get("thermal") or 0) > 0]
        slow = [e for e in sys_rows if throttled(e.get("cpu"))]
        L.append("## 手机状态（收音期间每半分钟一行）\n")
        L.append(f"共 {len(sys_rows)} 行；发热不是“正常”的 {len(hot)} 行，处理器被降速的 {len(slow)} 行，省电模式开着的 {sum(1 for e in sys_rows if e.get('powerSave'))} 行。\n")
        L.append("| 时刻 | 发热 | 离严重限速还有多远 | 电量 | 电池温度 | 电流 | 充电 | 本应用内存 MB | 系统剩余 MB | 本应用用处理器 % | 处理器（现在/允许/硬件 MHz） |\n|---|---|---|---|---|---|---|---|---|---|---|")
        for e in sys_rows[-240:]:
            L.append(f"| {fmt_t(e['t'])} | {THERMAL.get(e.get('thermal'), e.get('thermal'))} | {e.get('headroom', '—')} | {e.get('battery')}% | {e.get('batteryTempC', '—')} | "
                     f"{e.get('currentNow', '—')} | {'是' if e.get('charging') else '否'} | {e.get('rssMb', '—')} | {e.get('availMb', '—')}{' 紧张' if e.get('lowMem') else ''} | "
                     f"{e.get('cpuPct', '—')} | {e.get('cpu', '读不到')}{' **降速**' if throttled(e.get('cpu')) else ''} |")
        L.append("")
    pieces = [e for e in j if e.get("kind") == "asr_piece"]
    if pieces:
        odd = [e for e in pieces if e.get("seamChanged")]
        L.append("## 切口上按时刻留字（带着前后文一起听、只留本段）\n")
        L.append(f"共 {len(pieces)} 段；切口对字后和按时刻不一样的 {len(odd)} 段。段首裁掉的字如果前一段末尾（“前一段结尾”）里没有，就是丢了；"
                 "“留下”的开头如果和前一段结尾一样，就是重复了。\n")
        for e in pieces[-300:]:
            L.append(f"- {fmt_t(e['t'])} 带前 {e.get('beforeSec')} 秒、本段 {e.get('coreSec')} 秒、带后 {e.get('afterSec')} 秒"
                     f"{' **切口对字改过**' if e.get('seamChanged') else ''}  \n"
                     f"  前一段结尾：{e.get('prevTail', '')}  \n  段首裁掉：{e.get('head', '')}  \n  留下：{e.get('kept', '')}"
                     + (f"  \n  按时刻本来是：{e.get('byTime', '')}" if e.get("seamChanged") else "")
                     + (f"  \n  段尾裁掉：{e.get('tail')}" if e.get("tail") else ""))
        L.append("")
    ad = os.path.join(d, "amp")
    if os.path.isdir(ad):
        fs = sorted(n for n in os.listdir(ad) if n.endswith(".m4a"))
        if fs:
            L.append("## 放大后的整场录音（识别实际听到的那一路）\n")
            L.append("和 raw/ 同一个收音时钟。按 cut 行的 segStartMs 切之前，每个 m4a 文件开头先去掉 0.16 秒（2560 个采样，编码器前导），不然越往后越偏。\n")
            for n in fs:
                try:
                    a, b = n[4:-4].split("-")[:2]
                    L.append(f"- amp/{n}：开麦 {fmt_t(int(a))} 后第 {int(b) / 1000:.0f} 秒起")
                except ValueError:
                    L.append(f"- amp/{n}")
            L.append("")
    n_asr = sum(1 for e in j if e.get("kind") == "asr")
    n_mt = sum(1 for e in j if e.get("kind") == "mt")
    n_dr = sum(1 for e in j if e.get("kind") == "draft" and ("src" in e or "dst" in e))
    if n_asr or n_mt or n_dr:
        L.append("## 识别原样、草稿每一拍、送进翻译模型的内容\n")
        L.append(f"识别原样 {n_asr} 次、带文字的草稿 {n_dr} 拍、送翻译 {n_mt} 次，按时间顺序的全文在同目录 trace.txt。\n")
    return L


def trace_text(j) -> str:
    """按时间顺序把识别原样（字@秒）、切口留字、草稿每一拍、送进翻译模型的原样内容写成一份文字，方便逐句对着看"""
    out = []
    for e in j:
        k = e.get("kind")
        t = fmt_t(e["t"]) + f".{e['t'] % 1000:03d}" if isinstance(e.get("t"), int) else "?"
        if k == "asr":
            out.append(f"[{t}] 识别 #{e.get('id')} {e.get('model')} {e.get('lang') or ''} 录音 {e.get('sec')} 秒 用时 {e.get('ms')} ms\n  文字：{e.get('text', '')}\n  词元：{e.get('toks', '')}")
        elif k == "asr_piece":
            out.append(f"[{t}] 只留本段（识别 #{e.get('of')}）{e.get('lo')}–{e.get('hi')} 秒：留下“{e.get('kept', '')}”；段首裁掉“{e.get('head', '')}”；段尾裁掉“{e.get('tail', '')}”；"
                       f"前一段结尾“{e.get('prevTail', '')}”{'；切口对字改过，按时刻本来是“' + str(e.get('byTime', '')) + '”' if e.get('seamChanged') else ''}")
        elif k == "draft" and ("src" in e or "dst" in e):
            out.append(f"[{t}] 草稿 {e.get('stage')} 第 {e.get('epoch')} 段第 {e.get('n')} 拍：原文“{e.get('src', '')}”"
                       + (f"（最新一遍“{e['latest']}”）" if e.get("latest") and e.get("latest") != e.get("src") else "") + f" 译文“{e.get('dst', '')}”")
        elif k == "mt":
            head = f"[{t}] 翻译 {e.get('engine')} {e.get('model')} 用时 {e.get('ms')} ms"
            if e.get("engine") == "vnx":
                out.append(f"{head} {e.get('from')}→{e.get('to')}\n  送进去：{e.get('input', '')}"
                           + (f"\n  带的前文：{e['ctxSource']}\n  前文译文：{e['ctxTarget']}" if e.get("ctxSource") else "")
                           + f"\n  出来：{e.get('out', '（空）')}")
            else:
                body = f"（开头和上一次一样，只记结尾）…{e.get('promptTail', '')}" if e.get("sameHead") else e.get("prompt", "")
                out.append(f"{head} 提示词 {e.get('promptLen')} 字\n  送进去：{body}\n  出来：{e.get('out', '')}")
        elif k == "flag":
            out.append(f"[{t}] 用户标记：{FLAG_NAMES.get(e.get('type'), e.get('type'))} 原文“{e.get('src', '')}” 译文“{e.get('dst', '')}”")
        elif k == "turn":
            out.append(f"[{t}] ===== 定稿 {e.get('from')}→{e.get('to')}：{e.get('src', '')} ⇒ {e.get('dst', '')}")
    return "\n".join(out) + ("\n" if out else "")


def report(d) -> str:
    L = []
    info = os.path.join(d, "info.txt")
    L.append("# 诊断报告\n")
    prev = settings_diff(d)
    if prev:
        L.append("## 和上一包不同的设置（对比前先看）\n" + "\n".join(prev) + "\n")
    if os.path.exists(info):
        L.append("## 设备与版本\n```\n" + open(info, encoding="utf-8").read().strip() + "\n```\n")
    st = os.path.join(d, "selftest.json")
    if os.path.exists(st):   # 一键真机自测（M1，mtest-*.otdiag）：只有结果，没有对话记录
        L.append(selftest_section(json.load(open(st, encoding="utf-8"))))
    cr = os.path.join(d, "crashes.txt")
    if os.path.exists(cr):
        txt = open(cr, encoding="utf-8").read().strip()
        L.append("## 闪退记录（最近）\n```\n" + txt[-6000:] + "\n```\n")
    j = load_journal(d)
    turns = [e for e in j if e.get("kind") in ("turn", "text")]
    fails = [e for e in j if e.get("kind") == "fail"]
    online = [e for e in j if e.get("kind") == "online_fail"]
    models = [e for e in j if e.get("kind") == "model"]
    launches = [e for e in j if e.get("kind") == "launch"]
    bads = [e for e in j if e.get("kind") == "bad"]
    if bads:
        # 第二轮排查 E4：用户在对话页长按点了“这句译错了”。排在最前，下面给的 JSON 行可直接放进回归集（scene=user-marked）
        L.append(f"## 用户标记“这句译错了”（{len(bads)} 句，先看这里）\n")
        for i, e in enumerate(bads, 1):
            L.append(f"**{fmt_t(e['t'])}** {e.get('from')}→{e.get('to')} {e.get('tier', '')}" + ("（打字）" if e.get("typed") else "") + ("（联网）" if e.get("online") else ""))
            if e.get("heard") and e.get("heard") != e.get("src"):
                L.append(f"- 识别原样：{e['heard']}")
            L.append(f"- 原文：{e.get('src', '')}")
            L.append(f"- 译文：{e.get('dst', '')}")
            L.append(f"- 识别模型：{e.get('asrModel') or '—'}；翻译模型：{e.get('mtModel') or '—'}")
            if e.get("audio"):
                L.append(f"- 录音：audio/{e['audio']}")
            L.append("- 回归集一行：`" + json.dumps(bad_case(e, i), ensure_ascii=False) + "`")
            L.append("")
    L.append(f"## 概况\n句子 {len(turns)}，出错 {len(fails)}，联网失败 {len(online)}，模型切换 {len(models)}，启动 {len(launches)} 次\n")
    L.extend(flag_section(j))
    by = defaultdict(lambda: defaultdict(list))
    for e in turns:
        k = f"{e.get('from')}→{e.get('to')}"
        for f in ("asrMs", "mtMs", "firstMs", "queueMs"):
            if isinstance(e.get(f), (int, float)):
                by[k][f].append(e[f])
    if by:
        L.append("## 各方向耗时（毫秒：中位数 / 慢的 10%）\n")
        L.append("| 方向 | 句数 | 识别 | 翻译整句 | 翻译首字 | 排队 |\n|---|---|---|---|---|---|")
        for k, v in sorted(by.items()):
            def c(f):
                xs = v.get(f) or []
                return f"{int(statistics.median(xs))} / {int(pct(xs, 0.9))}" if xs else "—"
            n = max(len(x) for x in v.values())
            L.append(f"| {k} | {n} | {c('asrMs')} | {c('mtMs')} | {c('firstMs')} | {c('queueMs')} |")
        L.append("")
    if turns:
        L.append("## 每句话\n")
        for e in turns:
            head = f"**{fmt_t(e['t'])}** {e.get('side', '')} {e.get('from')}→{e.get('to')}"
            if e.get("tier"):
                head += f" {e['tier']}"
            if e.get("auto"):
                head += " 自动判断"
            L.append(head)
            if e.get("heard") and e.get("heard") != e.get("src"):
                L.append(f"- 识别原样：{e['heard']}")
            L.append(f"- 原文：{e.get('src', '')}")
            L.append(f"- 译文：{e.get('dst', '')}")
            if e.get("timing"):
                L.append(f"- 耗时：{e['timing']}")
            elif e.get("mtMs") is not None:
                L.append(f"- 翻译 {e['mtMs']} ms（{e.get('model')}）")
            for c in e.get("cuts") or []:
                L.append(f"- 段：{CUT_NAMES.get(c.get('cut'), c.get('cut'))}，收音第 {c.get('segStartMs', 0) / 1000:.1f}–{c.get('segEndMs', 0) / 1000:.1f} 秒，"
                         f"放大 {c.get('gainMin')}/{c.get('gainMed')}/{c.get('gainMax')}，放大前 {c.get('rawRmsDb')} dB")
            if e.get("asrModel") or e.get("pieces"):
                ps = "；".join(f"{p[0]}字 {p[1] or '沿用'} {p[2]}ms" for p in (e.get("pieces") or []) if isinstance(p, list) and len(p) >= 3)
                L.append(f"- 识别 {e.get('asrModel')}（草稿 {e.get('draftAsrModel')}，{e.get('asrScope')} {e.get('windowSec') or ''}）；翻译小段：{ps or '—'}；"
                         f"等翻译器 {e.get('mtWaitMs')} ms；开口到译文草稿 {e.get('draftMtFirstMs')} ms")
            if e.get("audio"):
                L.append(f"- 录音：audio/{e['audio']}（{e.get('audioSec', 0):.1f} 秒）")
            L.append("")
    caps = [e for e in j if e.get("kind") == "caption"]
    cap_ends = [e for e in j if e.get("kind") == "caption_end"]
    if caps:
        L.append(caption_section(caps, cap_ends))
    sd = os.path.join(d, "screen")
    if os.path.isdir(sd):
        vids = sorted(n for n in os.listdir(sd) if n.endswith(".mp4"))
        if vids:
            L.append("## 对话页录屏\n")
            for n in vids:
                try:
                    t0 = int(n.split("-")[1].split(".")[0])
                    L.append(f"- screen/{n}：{fmt_t(t0)} 开始（和上面每句话的时间对照）")
                except (IndexError, ValueError):
                    L.append(f"- screen/{n}")
            L.append("")
    L.extend(capture_sections(d, j))
    L.extend(trace_sections(d, j))
    tr = trace_text(j)
    if tr:
        with open(os.path.join(d, "trace.txt"), "w", encoding="utf-8") as f:
            f.write(tr)
    sets = [e for e in j if e.get("kind") in ("settings", "loaded")]
    if sets:
        L.append("## 设置改动与模型加载\n")
        for e in sets:
            L.append(f"- {fmt_t(e['t'])} " + (f"{e.get('key')} → {e.get('value')}" if e.get("kind") == "settings" else f"加载 {e.get('what')} {e.get('ms')} ms"))
        L.append("")
    if fails:
        L.append("## 出错\n")
        for e in fails:
            L.append(f"- {fmt_t(e['t'])} 显示“{e.get('shown')}”；实际：{e.get('error')}  \n  {e.get('stack', '')}")
        L.append("")
    if online:
        L.append("## 联网失败\n")
        for e in online:
            L.append(f"- {fmt_t(e['t'])} {e.get('error')}")
        L.append("")
    if models:
        L.append("## 模型切换\n")
        for e in models:
            L.append(f"- {fmt_t(e['t'])} {e.get('which')}：{e.get('desc')}")
        L.append("")
    return "\n".join(L)


CAP_FIELDS = [
    ("openToDraftMs", "开口→第一次草稿译文"),
    ("endToLineMs", "说完→原文定稿上屏"),
    ("endToTrMs", "说完→译文出来"),
    ("openToTrMs", "开口→译文出来"),
    ("queueMs", "定稿排队"),
    ("asrMs", "定稿识别"),
    ("grayAsrMs", "灰字识别"),
    ("mtMs", "快速翻译"),
    ("polishMs", "精修翻译"),
    ("segMs", "这段声音长度"),
]


def caption_section(caps, ends) -> str:
    """实时字幕（悬浮字幕）每句记录：各方向耗时中位数 / 慢的 10%，再逐句列出。耗时都是毫秒"""
    L = ["## 实时字幕\n"]
    by = defaultdict(lambda: defaultdict(list))
    how = defaultdict(lambda: defaultdict(int))
    for e in caps:
        k = f"{e.get('from')}→{e.get('to')}"
        for f, _ in CAP_FIELDS:
            if isinstance(e.get(f), (int, float)):
                by[k][f].append(e[f])
        how[k]["mt:" + str(e.get("mt"))] += 1
        how[k]["polish:" + str(e.get("polish"))] += 1
    L.append(f"共 {len(caps)} 句。耗时单位毫秒（中位数 / 慢的 10%）\n")
    for k in sorted(by):
        v = by[k]
        L.append(f"### {k}（{max(len(x) for x in v.values())} 句）\n")
        L.append("| 哪一段 | 中位数 | 慢的 10% | 句数 |\n|---|---|---|---|")
        for f, name in CAP_FIELDS:
            xs = v.get(f) or []
            if xs:
                L.append(f"| {name} | {int(statistics.median(xs))} | {int(pct(xs, 0.9))} | {len(xs)} |")
        L.append("")
        L.append("结果统计：" + "，".join(f"{a} {n}" for a, n in sorted(how[k].items())) + "\n")
    for e in ends:
        L.append(f"- {fmt_t(e['t'])} 关字幕：识别跟不上放下 {e.get('droppedFinals')} 段，无内容声音滤掉 {e.get('noiseDropped')} 段，"
                 f"出错跳过 {e.get('segErrors')} 段，过时没翻 {e.get('skipped')} 句，精修改了 {e.get('polished')} 句、来不及修 {e.get('polishSkipped')} 句")
    if ends:
        L.append("")
    L.append("### 每句\n")
    for e in caps[-200:]:
        t = "、".join(f"{name} {e[f]}" for f, name in CAP_FIELDS if isinstance(e.get(f), (int, float)))
        L.append(f"**{fmt_t(e['t'])}** {e.get('from')}→{e.get('to')}{' 自动判断' if e.get('auto') else ''}{' 紧跟' if e.get('eager') else ''}")
        L.append(f"- 原文：{e.get('src', '')}")
        if e.get("fastDst"):
            L.append(f"- 快速译文：{e['fastDst']}")
        L.append(f"- 译文：{e.get('dst', '')}")
        L.append(f"- 耗时：{t}；翻译 {e.get('mt')}，精修 {e.get('polish')}，当时还排着 {e.get('waiting')} 段")
        L.append("")
    return "\n".join(L)


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print(__doc__)
        sys.exit(2)
    print(report(sys.argv[1]))
