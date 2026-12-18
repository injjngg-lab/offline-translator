"""生成中文朗读（Matcha zh-en）用的英文发音词典 app/src/main/assets/tts/lexicon-en.txt.gz.dat。

sherpa-onnx 2.x 去掉了内置的 eSpeak-NG，Matcha zh-en 遇到 lexicon.txt 里没有的英文词会直接跳过不念
（日志 "OOV word skipped"）。模型的 tokens.txt 就是 eSpeak 的 IPA 音素，所以这里离线用 espeak-ng（en-us --ipa）
给常用英文词（wordfreq 前 N 个 + 少量补充词）生成发音，只留音素都在 tokens.txt 里的词。App 运行时不需要 espeak-ng。

用法：python3 scripts/gen_lexicon_en.py matcha-icefall-zh-en/tokens.txt lexicon-en.txt 60000
      gzip -9 -c lexicon-en.txt > app/src/main/assets/tts/lexicon-en.txt.gz.dat
需要：apt install espeak-ng；pip install wordfreq
"""
import re, subprocess, sys
from concurrent.futures import ThreadPoolExecutor
from wordfreq import top_n_list
toks = set(l.split()[0] for l in open(sys.argv[1], encoding='utf-8') if l.split())
words = [w for w in top_n_list('en', int(sys.argv[3])) if re.fullmatch(r"[a-z]+(?:'[a-z]+)?", w)]
extra = "iphone ipad wifi wechat alipay starbucks mcdonald's kfc uber taxi okay ok daddy mommy babe baby honey".split()
words = list(dict.fromkeys(words + extra))
def ipa(w):
    s = subprocess.run(['espeak-ng', '-q', '-v', 'en-us', '--ipa', w], capture_output=True, text=True).stdout
    s = ''.join(s.split())
    if not s or any(c not in toks for c in s):
        return None
    return w + ' ' + ' '.join(s)
with ThreadPoolExecutor(8) as ex:
    rows = [r for r in ex.map(ipa, words, chunksize=200) if r]
open(sys.argv[2], 'w', encoding='utf-8').write('\n'.join(rows) + '\n')
print(len(words), len(rows))
