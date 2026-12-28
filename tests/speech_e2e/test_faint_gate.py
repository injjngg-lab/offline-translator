"""FaintGate（很小声时放宽门槛要先确认有人说话）：和 FaintGateTest.kt 同一组数，外加纯底噪不许被当成说话"""
import sys
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).parent))
import app_chain as ac  # noqa: E402
import smart_cut as sc  # noqa: E402


def test_noise_scores_never_open():
    p = np.array([0.49 if i % 7 == 0 else 0.36 for i in range(2000)] + [0.9 if i % 10 == 0 else 0.3 for i in range(50)])
    assert not sc.faint_gate(p, np.ones(len(p), bool)).any()


def test_speech_opens_for_ten_seconds():
    p = np.r_[0.6, 0.6, np.full(400, 0.33)]
    on = sc.faint_gate(p, np.ones(len(p), bool))
    assert not on[0] and on[1] and on[2:].sum() == 312 and on[2:314].all()
    assert not sc.faint_gate(p, np.zeros(len(p), bool)).any()


def test_quiet_room_is_not_speech():
    r = np.random.default_rng(1)
    n = ac.SR * 20
    white = r.normal(size=n)
    f = np.fft.rfft(white)
    k = np.maximum(np.arange(len(f)), 1)
    for x in (white, np.fft.irfft(f / np.sqrt(k), n)):
        for db in (-60, -70):
            boosts, needs = [], []
            y = np.asarray(ac.auto_gain((x / x.std() * 10 ** (db / 20)).astype(np.float32), boosts, needs), np.float32)
            p = sc.TenVad().windows(y, 0.42, np.array(needs) >= ac.FAINT_NEED)
            assert (p >= 0.5).mean() < 0.05
