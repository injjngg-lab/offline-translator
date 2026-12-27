#!/usr/bin/env bash
# R63：给安装包准备固定签名密钥（每个包签名一样 → 新包能直接覆盖安装、App 内更新，模型不用重下）。
#
# 密钥只以加密形式存在 release “app-signing-key” 里（公开仓库里只有密文）：
#   app-signing.p12.enc          用仓库密钥 HF_TOKEN 派生的口令加密（CI 解密用）
#   app-signing-backup.*.enc     用 scripts/ci/signing-backup-pub.pem 加密的备份（私钥只在项目私有文件夹，HF_TOKEN 换了也能找回）
# 第一次运行时生成密钥并上传；以后都下载同一份。几个分支同时第一次运行时，上传只有一个能成功，其他的改用它的。
# 没有 HF_TOKEN（外部 PR）就什么也不做，gradle 退回调试签名。
set -euo pipefail
if [ -z "${SIGN_SEED:-}" ]; then
  echo "没有签名口令来源（外部 PR？），本次用调试签名"; exit 0
fi
pass=$(printf 'offline-translator-apk-sign-v1:%s' "$SIGN_SEED" | sha256sum | cut -c1-48)
echo "::add-mask::$pass"
repo="${GITHUB_REPOSITORY}"
tag=app-signing-key
dir="${RUNNER_TEMP:-/tmp}/signing"; rm -rf "$dir"; mkdir -p "$dir"
pub="$(pwd)/scripts/ci/signing-backup-pub.pem"
cd "$dir"
export PASSX="$pass"

fetch() { gh release download "$tag" -R "$repo" -p app-signing.p12.enc -D "$dir" --clobber >/dev/null 2>&1; }

if ! fetch; then
  echo "还没有固定签名密钥，生成一把"
  keytool -genkeypair -keystore new.p12 -storetype PKCS12 -alias app -keyalg RSA -keysize 4096 -validity 36500 \
    -storepass "$pass" -keypass "$pass" -dname "CN=Offline Translator" >/dev/null 2>&1
  openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt -in new.p12 -out app-signing.p12.enc -pass env:PASSX
  gh release view "$tag" -R "$repo" >/dev/null 2>&1 || \
    gh release create "$tag" -R "$repo" --prerelease --title "安装包签名密钥（加密）" \
      --notes "CI 专用：安装包固定签名密钥的加密存档，别删（删了以后的新包装不上旧包）。说明见 scripts/ci/signing_key.sh。" >/dev/null 2>&1 || true
  if gh release upload "$tag" -R "$repo" app-signing.p12.enc >/dev/null 2>&1; then
    # 备份：随机口令加密密钥，口令用备份公钥加密
    k=$(openssl rand -hex 32)
    printf '%s' "$k" > k.txt
    openssl enc -aes-256-cbc -pbkdf2 -iter 200000 -salt -in new.p12 -out app-signing-backup.p12.enc -pass file:k.txt
    openssl pkeyutl -encrypt -pubin -inkey "$pub" -pkeyopt rsa_padding_mode:oaep -in k.txt -out app-signing-backup.key.enc
    printf '%s' "$pass" > p.txt
    openssl pkeyutl -encrypt -pubin -inkey "$pub" -pkeyopt rsa_padding_mode:oaep -in p.txt -out app-signing-backup.pass.enc
    rm -f k.txt p.txt
    gh release upload "$tag" -R "$repo" app-signing-backup.p12.enc app-signing-backup.key.enc app-signing-backup.pass.enc --clobber >/dev/null 2>&1 || \
      echo "::warning::签名密钥备份上传失败（不影响打包）"
    echo "已生成并上传固定签名密钥"
  else
    echo "别的打包已先上传了密钥，改用那一份"
    rm -f app-signing.p12.enc
    sleep 5
    fetch
  fi
  rm -f new.p12
fi

if ! openssl enc -d -aes-256-cbc -pbkdf2 -iter 200000 -in app-signing.p12.enc -out app-signing.p12 -pass env:PASSX 2>/dev/null; then
  echo "::warning::签名密钥解不开（HF_TOKEN 换过？用 /mnt/project-files/app-signing 的备份私钥找回），本次用调试签名"
  rm -f app-signing.p12; exit 0
fi
{
  echo "APP_SIGNING_KEYSTORE=$dir/app-signing.p12"
  echo "APP_SIGNING_PASS=$pass"
} >> "$GITHUB_ENV"
echo "固定签名已就绪"
