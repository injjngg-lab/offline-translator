"""BesideGate（旁边小声的人声要求更严，连续听得很清楚就放行）：和 BesideGateTest.kt 同一组数；
beside_tail（先切后剩下的轻声尾巴不交）：和 LongTurnCutTest.kt 同一组数"""
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).parent))
import app_chain as ac  # noqa: E402
import smart_cut as sc  # noqa: E402


def gate(parts, usual=0.4):
    """parts = [(窗数, 说话检测的分, 音量)]"""
    p = np.concatenate([np.full(n, v) for n, v, _ in parts])
    x = np.concatenate([np.full(n * 512, a) for n, _, a in parts])
    return sc.beside_gate(p, x, usual)


def strict(th):
    return int((th > 0.79).sum())


def test_side_talk_needs_more():
    # 说话的人 0.1，停下后旁边 0.01（低 20 dB）含糊的人声：头 5 窗还算说话人的余音，之后要求更严
    th = gate([(30, 0.9, 0.1), (40, 0.6, 0.01)])
    assert strict(th[:34]) == 0 and strict(th[34:]) == 36


def test_clear_partner_is_let_through():
    # 隔着桌子的另一位也低 20 dB，但听得很清楚：放行，中间轻一点的音节也不再卡；停够 0.6 秒后重新算
    th = gate([(30, 0.9, 0.1), (20, 0.1, 0.0001), (4, 0.95, 0.01), (30, 0.5, 0.01), (19, 0.1, 0.0001), (5, 0.5, 0.01)])
    assert strict(th[34:50]) == 16 and strict(th[50:53]) == 3
    assert strict(th[53:101]) == 0 and strict(th[102:]) == 6


def test_very_quiet_recording_is_left_alone():
    # 放大封顶还不够响的窗不管；最后一窗恢复正常音量又管
    p, x = np.r_[np.full(30, .9), np.full(41, .6)], np.r_[np.full(30 * 512, .1), np.full(41 * 512, .01)]
    assert strict(sc.beside_gate(p, x, 0.3, capped=np.r_[np.ones(70, bool), False])) == 1


def test_a_bit_softer_or_alone_is_normal():
    assert strict(gate([(30, 0.9, 0.1), (40, 0.6, 0.03)])) == 0   # 只低 10 dB
    assert strict(gate([(200, 0.6, 0.001)])) == 0                 # 一直这么小声，没有更响的人


def tail(rest, *parts):
    """parts = [(秒, 音量)]，最后 rest 秒是没交出去的"""
    return ac.beside_tail(np.concatenate([np.full(int(s * 16000), a, np.float32) for s, a in parts]), int(rest * 16000))


def test_soft_tail_is_not_another_sentence():
    assert tail(0.8, (2.0, 0.1), (0.4, 0.01), (0.8, 0.012))          # 停下后一直是低 18 dB 的旁人声
    assert not tail(0.8, (2.0, 0.1), (0.4, 0.03), (0.8, 0.03))       # 只轻 10 dB：说话的人声音变轻
    assert not tail(0.8, (2.0, 0.1), (0.4, 0.0005), (0.8, 0.01))     # 从安静里冒出来：远的那位接了一句短话
    assert not tail(1.2, (2.0, 0.1), (0.4, 0.01), (0.4, 0.0005), (0.8, 0.01))   # 旁人声停了、远的那位才开口
    assert not tail(0.05, (2.0, 0.1), (0.05, 0.001))                 # 太短不判
