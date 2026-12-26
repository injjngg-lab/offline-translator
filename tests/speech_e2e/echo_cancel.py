"""朗读期间不丢话（J1，D-015）：用 App 自己朗读的声音当参考，从麦克风里减掉回声。

App 侧对照实现：app/src/main/java/com/offlinetranslator/app/audio/EchoCanceller.kt（算法、常数一致，改一边要改另一边）。

为什么自己写：朗读的声音是 App 自己放的，参考信号现成；系统回声消除要切 VOICE_COMMUNICATION 录音源（会带降噪、
改音量通道、各家手机效果不一，12-19 调研结论：别全程切）。算法是经典做法，参考 Speex MDF（Valin 2007,
“On Adjusting the Learning Rate in Frequency Domain Echo Cancellation With Double-Talk”）：
  1. 粗对齐：参考和麦克风做互相关找“喇叭→麦克风”的整体延迟（手机播放缓冲 50–300 ms 不确定），参考先延后这么多；
  2. 分块频域自适应滤波（重叠保留，块 256 点=16 ms，16 块=256 ms 回声尾巴）估出回声、从麦克风减掉；
  3. 学习速率按 Speex 的“回声泄漏估计”自动调：对方（近端）在说话时几乎不学，防止把人声当回声学走；
  4. 残余回声压制：按泄漏估计算每个频点还剩多少回声，做维纳式压低（有下限，不把人声压没）。
只在朗读期间（和朗读结束后一小段余音）开着；没朗读时麦克风原样通过，识别结果和原来一样。
"""
import numpy as np

SR = 16000
BLOCK = 256                 # 每块 16 ms
PARTS = 16                  # 滤波器 16 块 = 256 ms 回声尾巴（粗对齐后够用）
MAX_DELAY = SR // 2         # 粗对齐最多找 500 ms
DELAY_EVERY = 32            # 每 32 块重新找一次延迟
DELAY_MARGIN = SR * 24 // 1000   # 对齐时留 24 ms 余量，防止找到的峰稍晚导致因果性被破坏
RES_FLOOR = 0.06            # 残余回声压制最多压到 -24 dB
MU0 = 0.5                   # 没收敛前的固定学习速率（归一化后）
DELTA = 2 * BLOCK * 1e-5 * PARTS   # 归一化的正则项（约 -50 dBFS 底噪），参考很小声时不至于步长爆掉
ECHO_MIN = 1e-6             # 回声估计每点功率低于它（约 -60 dBFS）当没有回声
DT_RATIO = 4.0              # 残差比“只有回声时”大 6 dB 以上才当有人在说
FLOOR_BLOCKS = 250          # “只有回声时的比值”看最近 250 块（4 秒）
FLOOR_PCT = 60              # 取其中第 60 百分位当“平时只有回声时”的水平
COLD_RATIO = 0.3            # 还没攒够时假定残差是回声估计的 0.3 倍（刚开始滤波器没学好）
GATE_HOLD = 30              # 判定有人说话后至少 30 块（480 ms）不压（12 块时字与字之间的空隙会被压掉，实测双讲错字多 2–12 点）
GATE_FLOOR = 0.03           # 只有回声的块压到 -30 dB
RES_OVER = 2.0              # 残余回声估计放大倍数（宁可多压一点回声）


class EchoCanceller:
    def __init__(self, block=BLOCK, parts=PARTS):
        self.n = block
        self.m = parts
        self.nb = block + 1
        self.reset()

    def reset(self):
        n, m = self.n, self.m
        self.W = np.zeros((m, self.nb), np.complex128)     # 各块滤波器（频域）
        self.X = np.zeros((m, self.nb), np.complex128)     # 最近 m 块参考（频域，每块是前后两块拼起来）
        self.prev_x = np.zeros(n)
        self.power = np.ones(self.nb)                      # 参考每个频点的平滑功率
        self.Eh = np.zeros(self.nb)
        self.Yh = np.zeros(self.nb)
        self.Pey = 1.0
        self.Pyy = 1.0
        self.leak = 0.0
        self.sum_adapt = 0.0
        self.adapted = False
        self.count = 0                                     # 轮流做梯度约束的计数
        self.res_gain = np.ones(self.nb)
        self.prev_e = np.zeros(n)                          # 残余压制用的重叠（输出比输入晚一块 16 ms）
        self.ola_tail = np.zeros(n)
        self.ratios = []      # 最近只有回声时 残差/回声估计 的比值
        self.see_s = 0.0
        self.syy_s = 0.0
        self.hold = 0
        self.gate_g = 1.0
        self.win = np.sqrt(np.hanning(2 * n + 1)[:2 * n])  # 平方根汉宁窗，50% 重叠合成

    def process(self, mic, ref):
        """mic、ref 都是 BLOCK 点（ref 已粗对齐）。返回去掉回声后的 BLOCK 点。"""
        n, m = self.n, self.m
        mic = np.asarray(mic, np.float64)
        ref = np.asarray(ref, np.float64)
        # 新一块参考进历史
        self.X = np.roll(self.X, 1, axis=0)
        self.X[0] = np.fft.rfft(np.concatenate([self.prev_x, ref]))
        self.prev_x = ref
        # 估回声
        Y = np.sum(self.W * self.X, axis=0)
        y = np.fft.irfft(Y)[n:]
        e = mic - y
        E = np.fft.rfft(np.concatenate([np.zeros(n), e]))
        Yf = np.abs(np.fft.rfft(np.concatenate([np.zeros(n), y]))) ** 2
        Rf = np.abs(E) ** 2
        Xf = np.abs(self.X[0]) ** 2
        Sxx = float(ref @ ref)
        See = float(e @ e)
        Syy = float(y @ y)
        Sey = float(e @ y)
        Sdd = float(mic @ mic)
        # 参考功率（每个频点，滤波器覆盖的所有块加起来）平滑；只用当前块会在一句话刚结束时步长暴涨发散
        self.power = 0.65 * self.power + 0.35 * np.sum(np.abs(self.X) ** 2, axis=0)
        # 泄漏估计（Speex：回声估计功率的变化和残差功率的变化有多相关）
        eh_cur = Rf - self.Eh
        yh_cur = Yf - self.Yh
        pey = float(eh_cur @ yh_cur)
        pyy = float(yh_cur @ yh_cur)
        self.Eh = 0.95 * self.Eh + 0.05 * Rf
        self.Yh = 0.95 * self.Yh + 0.05 * Yf
        pyy = np.sqrt(pyy)
        pey = pey / (pyy + 1e-9)
        tmp = max(0.0, min(1.0, 0.0001 + 0.0002 * Sxx / (n * 1000.0 + 1)))  # 参考越响学得越快
        tmp = max(tmp, 0.005)
        self.Pey = (1 - tmp) * self.Pey + tmp * pey
        self.Pyy = (1 - tmp) * self.Pyy + tmp * pyy
        if self.Pyy < 1e-12:
            self.Pyy = 1e-12
        if self.Pey < 0.005 * self.Pyy:
            self.Pey = 0.005 * self.Pyy
        if self.Pey > self.Pyy:
            self.Pey = self.Pyy
        self.leak = self.Pey / self.Pyy
        if self.leak > 0.5:
            self.leak = 0.5
        # 残差里回声占多少（RER），决定学多快
        RER = (0.0001 * Sxx + 3.0 * self.leak * Syy) / (See + 1e-9)
        if RER < Sey * Sey / (1 + See * Syy):
            RER = Sey * Sey / (1 + See * Syy)
        RER = min(RER, 0.5)
        # 没收敛前：参考够响、且麦克风不比回声预期大太多时用固定速率学
        if not self.adapted:
            if Sxx > n * 1e-4 and See < 1.5 * Sdd + 1e-9:
                self.sum_adapt += 1.0
            if self.sum_adapt > m * 3:
                self.adapted = True
            if Sxx > n * 1e-5:
                step = np.full(self.nb, MU0) / (self.power + DELTA)
                step *= min(1.0, 2 * Sdd / (See + Sdd + 1e-9))  # 残差比麦克风还大（多半在发散或有人在说）就学慢点
            else:
                step = np.zeros(self.nb)
        else:
            ee = Rf + 1e-9
            r = np.minimum(self.leak * Yf, 0.5 * ee)   # Speex 同样封顶：步长最多 0.5
            r = 0.7 * r + 0.3 * RER * ee
            step = 2 * MU0 * r / (ee * (self.power + DELTA))
        if Sxx > n * 1e-7:
            G = step * E
            # D-016 提速：梯度约束（时域截断）每块只做第 0 段 + 轮到的一段（Speex MDF 的 AUMDF 做法），
            # 其余段直接在频域累加，每块的反/正 FFT 从 2×16 次降到 2×2 次
            rot = 1 + self.count % (m - 1) if m > 1 else 0
            self.count += 1
            for k in range(m):
                upd = np.conj(self.X[k]) * G
                if k == 0 or k == rot:
                    w = np.fft.irfft(self.W[k] + upd)
                    w[n:] = 0.0                       # 梯度约束（重叠保留）
                    self.W[k] = np.fft.rfft(w)
                else:
                    self.W[k] = self.W[k] + upd
        # 残余回声压制（只在有参考时）
        out = self._suppress(e, Yf, Rf, Sxx)
        out = out * self._gate(See, Syy)
        return out.astype(np.float32)

    def _gate(self, See, Syy):
        """只有回声没人说话的块整块压低：残差/回声估计 比“平时只有回声时”的比值高出 DT_RATIO 倍才当有人在说
        （双讲），保持 GATE_HOLD 块不压，免得切掉字尾。没有回声估计（没在朗读）时不压。"""
        n = self.n
        self.see_s = 0.5 * self.see_s + 0.5 * See
        self.syy_s = 0.5 * self.syy_s + 0.5 * Syy
        if self.syy_s < n * ECHO_MIN:
            self.hold = 0
            g = 1.0
        else:
            r = self.see_s / (self.syy_s + 1e-12)
            hist = self.ratios
            floor = float(np.percentile(hist, FLOOR_PCT)) if len(hist) >= 20 else COLD_RATIO
            if len(hist) >= 20 and r > DT_RATIO * floor:
                self.hold = GATE_HOLD
            else:
                hist.append(r)
                if len(hist) > FLOOR_BLOCKS:
                    del hist[0]
            if self.hold > 0:
                self.hold -= 1
                g = 1.0
            else:
                g = GATE_FLOOR
        # 平滑一下，避免块边界咔哒声：变大一块到位，变小分两三块
        self.gate_g = g if g > self.gate_g else 0.5 * self.gate_g + 0.5 * g
        return self.gate_g

    def _suppress(self, e, Yf, Rf, Sxx):
        n = self.n
        # 残余回声 ≈ 泄漏 × 回声估计功率；按块算增益，块内用同一个增益（简单、无相位问题）
        frame = np.concatenate([self.prev_e, e]) * self.win
        F = np.fft.rfft(frame)
        P = np.abs(F) ** 2 + 1e-12
        res = RES_OVER * max(self.leak, 0.05) * Yf
        g = np.clip(1.0 - res / (P + 1e-12), RES_FLOOR, 1.0)
        # 压得快、放得慢（回声尾巴一般比人声衰减慢）
        self.res_gain = np.where(g < self.res_gain, g, 0.7 * self.res_gain + 0.3 * g)
        out_frame = np.fft.irfft(F * self.res_gain) * self.win
        # 重叠相加：本块输出 = 上一帧后半 + 这帧前半
        out = self.ola_tail + out_frame[:n]
        self.ola_tail = out_frame[n:]
        self.prev_e = e
        return out


def estimate_delay(mic, ref, max_delay=MAX_DELAY):
    """GCC-PHAT 找参考到麦克风的延迟（样本数）；找不到明显的峰返回 None。"""
    L = len(mic)
    nfft = 1
    while nfft < L + max_delay:
        nfft *= 2
    M = np.fft.rfft(mic, nfft)
    R = np.fft.rfft(ref, nfft)
    C = M * np.conj(R)
    C /= np.abs(C) + 1e-9
    c = np.fft.irfft(C, nfft)[: max_delay]
    k = int(np.argmax(c))
    peak = c[k]
    rest = np.delete(c, slice(max(0, k - 32), k + 32))
    if peak < 4 * (np.std(rest) + 1e-12):
        return None
    return k


class EchoPipeline:
    """整条：攒参考 → 粗对齐 → 分块消回声。push(mic_block, ref_block) 每次一块，ref 是同一时刻送去播放的声音。"""

    def __init__(self):
        self.ec = EchoCanceller()
        self.ref_hist = np.zeros(0, np.float32)
        self.mic_hist = np.zeros(0, np.float32)
        self.delay = None
        self.cand = None
        self.t = 0
        self.ref_buf = np.zeros(MAX_DELAY + BLOCK * 2, np.float32)

    def state(self):
        """存下学好的滤波器和延迟（App 存到文件，下次开对话直接用，第一句朗读就不用从零学）"""
        return {"W": self.ec.W.copy(), "delay": self.delay}

    def load(self, st):
        """接着用存下的滤波器（实测第一句朗读时插话错字 71/94/110% → 40/57/76%，只朗读误识别字 170 → 26；
        连“只有回声时的比值”一起存反而变差，不存）"""
        self.delay = st["delay"]
        self.ec.W = st["W"].copy()
        self.ec.adapted = True
        self.ec.sum_adapt = self.ec.m * 3 + 1
        self.ec.count = 0

    def push(self, mic, ref):
        self.ref_buf = np.concatenate([self.ref_buf[BLOCK:], ref])
        self.ref_hist = np.concatenate([self.ref_hist, ref])[-SR * 2:]
        self.mic_hist = np.concatenate([self.mic_hist, mic])[-SR * 2:]
        self.t += 1
        # 每 32 块（约 0.5 秒，参考有声音时）重新找一次延迟；连续两次都找到同一个新延迟（差 ≤16 ms）才换，换了重置滤波器
        # （双讲时互相关可能找错，只信连续两次一致的）
        if self.t % DELAY_EVERY == 0 and len(self.ref_hist) >= SR and np.mean(self.ref_hist[-SR:] ** 2) > 1e-6:
            d = estimate_delay(self.mic_hist, self.ref_hist)
            if d is not None:
                d = max(0, d - DELAY_MARGIN)
                tol = SR * 16 // 1000
                if self.delay is None or abs(d - self.delay) > tol:
                    if self.delay is None or (self.cand is not None and abs(d - self.cand) <= tol):
                        self.delay = d
                        self.cand = None
                        self.ec.reset()
                    else:
                        self.cand = d
                else:
                    self.cand = None
        dl = self.delay or 0
        end = len(self.ref_buf) - dl
        aligned = self.ref_buf[end - BLOCK:end]
        return self.ec.process(mic, aligned)
