#!/usr/bin/env python3
"""解开 App“上传诊断数据”生成的加密包（R71，D-001G）。

格式（见 app/.../diag/DiagPackage.kt）：
  b"OTDIAG1\\n" | 2 字节大端：包住的密钥长度 | RSA-OAEP(SHA-256, MGF1-SHA-256) 包住的 AES-256 密钥 | 12 字节 IV | AES-GCM 密文+16 字节校验
解出来是一个 zip：info.txt、crashes.txt、settings.json、journal.jsonl、logcat.txt、audio/*.wav、history/*.json。

用法：python3 tests/tools/diag_decrypt.py 包.otdiag 私钥.pem 输出目录
私钥只放项目私有文件夹，不进仓库。
"""
import io
import sys
import zipfile

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

MAGIC = b"OTDIAG1\n"


def decrypt(data: bytes, priv_pem: bytes) -> bytes:
    if not data.startswith(MAGIC):
        raise ValueError("不是诊断包（开头不对）")
    p = len(MAGIC)
    n = (data[p] << 8) | data[p + 1]
    p += 2
    wrapped = data[p:p + n]
    p += n
    iv = data[p:p + 12]
    p += 12
    key = serialization.load_pem_private_key(priv_pem, password=None).decrypt(
        wrapped,
        padding.OAEP(mgf=padding.MGF1(algorithm=hashes.SHA256()), algorithm=hashes.SHA256(), label=None),
    )
    return AESGCM(key).decrypt(iv, data[p:], None)


def extract(data: bytes, priv_pem: bytes, out_dir: str) -> list:
    z = zipfile.ZipFile(io.BytesIO(decrypt(data, priv_pem)))
    for n in z.namelist():
        if n.startswith("/") or ".." in n.split("/"):
            raise ValueError(f"包里有不安全的路径：{n}")
    z.extractall(out_dir)
    return z.namelist()


def main():
    if len(sys.argv) != 4:
        print(__doc__)
        sys.exit(2)
    names = extract(open(sys.argv[1], "rb").read(), open(sys.argv[2], "rb").read(), sys.argv[3])
    print(f"解开 {len(names)} 个文件 → {sys.argv[3]}")


if __name__ == "__main__":
    main()
