#!/usr/bin/env bash
# 下载可公开获取的真人录音测试集（第一个 parquet 分片），保存为 {语言}__{名称}.parquet。失败就跳过。
OUT=${1:-real}
get() { # 语言 名称 数据集 config split
  url=$(curl -fsSL "https://huggingface.co/api/datasets/$3/parquet/$4/$5" 2>/dev/null | jq -r '.[0]' 2>/dev/null)
  [ -n "$url" ] && [ "$url" != null ] && curl -fsSL -o "$OUT/$1__$2.parquet" "$url" && echo "OK $1 $2" || echo "跳过 $1 $2"
}
get ja reazonspeech japanese-asr/ja_asr.reazonspeech_test default test   # 日本电视节目真人语音（接近自然口语）
get ja commonvoice japanese-asr/ja_asr.common_voice_8_0 default test
# anime_nsfw 不再下载（D-007L 12-16）：动画/游戏配音角色年龄无法核实，按“拿不准宁可不用”排除；SFW 分割保留
get ja anime_sfw joujiboi/japanese-anime-speech-v2 default sfw
get ko zeroth kresnik/zeroth_korean default test
get vi bud500 linhtran92/viet_bud500 default test                     # 播客/视频真人语音
get vi fpt_fosd doof-ferb/fpt_fosd default train
