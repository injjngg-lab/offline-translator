"""比较两个 GGUF 模型的词表：大小、分词方式、特殊词元、同一编号的词是否相同、共有多少词。

投机解码要求草稿和主模型词表一致；不一致时看能不能“按文字转换”草稿（草稿猜的词元先还原成文字，再用主模型的分词切）。
用法：python3 -I tests/perf/vocab_compare.py 主模型.gguf 草稿.gguf --gguf-py app/src/main/cpp/llama.cpp/gguf-py
"""
import argparse
import sys


def load(path):
    from gguf import GGUFReader
    r = GGUFReader(path)
    f = r.fields['tokenizer.ggml.tokens']
    toks = [bytes(f.parts[i]).decode('utf-8', 'replace') for i in f.data]
    tt = r.fields['tokenizer.ggml.token_type']
    types = [int(tt.parts[i][0]) for i in tt.data]
    meta = {}
    for k in r.fields:
        if k.startswith('tokenizer.ggml.') and k.split('.')[-1] not in ('tokens', 'merges', 'token_type', 'scores'):
            fld = r.fields[k]
            v = fld.parts[fld.data[0]] if fld.data else None
            if v is not None and getattr(v, 'dtype', None) is not None and v.dtype.kind == 'u' and v.itemsize == 1:
                v = bytes(v).decode('utf-8', 'replace')
            elif v is not None and hasattr(v, 'tolist'):
                v = v.tolist()
            meta[k] = v
        if k == 'general.architecture':
            meta[k] = bytes(r.fields[k].parts[r.fields[k].data[0]]).decode()
    return toks, types, meta


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('target')
    ap.add_argument('draft')
    ap.add_argument('--gguf-py', default='app/src/main/cpp/llama.cpp/gguf-py')
    a = ap.parse_args()
    sys.path.insert(0, a.gguf_py)
    t, tt, tm = load(a.target)
    d, dt, dm = load(a.draft)
    print(f'主模型词表 {len(t)}，草稿 {len(d)}')
    for k in sorted(set(tm) | set(dm)):
        print(f'  {k}: 主 {tm.get(k)!r}  草稿 {dm.get(k)!r}')
    n = min(len(t), len(d))
    same = sum(1 for i in range(n) if t[i] == d[i])
    first_diff = next((i for i in range(n) if t[i] != d[i]), None)
    print(f'同编号同文字：{same}/{n}；第一个不同的编号：{first_diff}')
    if first_diff is not None:
        for i in range(first_diff, min(first_diff + 8, n)):
            print(f'  #{i}: 主 {t[i]!r}  草稿 {d[i]!r}')
    st, sd = set(t), set(d)
    print(f'两边都有的词（不论编号）：{len(st & sd)}；只在主模型：{len(st - sd)}；只在草稿：{len(sd - st)}')
    print('普通词（type 1）数：主', sum(1 for x in tt if x == 1), '草稿', sum(1 for x in dt if x == 1))
    norm_t = {w for w, ty in zip(t, tt) if ty == 1}
    norm_d = {w for w, ty in zip(d, dt) if ty == 1}
    print(f'普通词交集 {len(norm_t & norm_d)}')
    print('主模型特殊词（前 12 个）：', [w for w, ty in zip(t, tt) if ty == 3][:12])
    print('草稿特殊词（前 12 个）：', [w for w, ty in zip(d, dt) if ty == 3][:12])


if __name__ == '__main__':
    main()
