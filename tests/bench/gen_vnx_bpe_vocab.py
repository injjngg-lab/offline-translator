"""B4（12-27）：英语 VoxNexus 24M 识别模型的热词要 bpe 词表（sherpa modeling_unit=bpe 的 bpe_vocab），模型包里只有 tokens.txt。
按 tokens.txt 生成：每个片段一行“片段<TAB>分数”，长的片段分数高（编码时优先整段匹配）。
App 用 assets/asr/voxnexus-en-24m.bpe.vocab；本机实测（3532 句普通录音）不给热词时和原来逐句一样，给“我的词表”时能纠回听错的词。
用法：python3 tests/bench/gen_vnx_bpe_vocab.py <模型目录>/tokens.txt
"""
import sys
from pathlib import Path

OUT = Path(__file__).resolve().parents[2] / "app/src/main/assets/asr/voxnexus-en-24m.bpe.vocab"


def main():
    toks = [line.split()[0] for line in open(sys.argv[1], encoding="utf-8") if line.strip()]
    with open(OUT, "w", encoding="utf-8") as f:
        for i, p in enumerate(toks):
            f.write(f"{p}\t{0 if i < 3 else -1.0 / len(p) - i * 1e-6}\n")
    print(len(toks), "→", OUT.name)


if __name__ == "__main__":
    main()
