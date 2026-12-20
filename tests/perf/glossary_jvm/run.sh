#!/usr/bin/env bash
# 用法：tests/perf/glossary_jvm/run.sh <TermGlossary.kt> <句子目录> <输出 perf.json> <输出逐句结果>
# 用 Gradle 自带的 Kotlin 编译器（不用安卓工具链）把 App 的 TermGlossary.kt 和本目录的测量程序编成 JVM 程序跑。
# 句子目录：每种语言一个 <语言>.txt（D-017 用 tests/speech_e2e/scripts 的台词 + 字幕流各 2 万句，见 prep.py）。
set -euo pipefail
HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/../../.." && pwd)
GL=${GRADLE_LIB:-$(dirname "$(readlink -f "$(command -v gradle)")")/../lib}
jar() { ls "$GL"/$1-[0-9]*.jar | head -1; }
LIB="$(jar kotlin-stdlib):$(jar kotlinx-serialization-core-jvm):$(jar kotlinx-serialization-json-jvm)"
CP="$(jar kotlin-compiler-embeddable):$(jar kotlin-script-runtime):$(jar kotlin-reflect):$(jar trove4j):$(jar kotlin-daemon-embeddable):$(ls "$GL"/annotations-[0-9]*.jar | head -1):$(jar kotlinx-coroutines-core-jvm):$LIB"
W=$(mktemp -d)
cp "$ROOT/app/src/main/java/com/offlinetranslator/app/core/Lang.kt" "$W/"
# 去掉安卓专用的加载函数（只用 parse）
sed -e '/^import android.content.Context/d' -e '/fun load(context: Context)/,/^        }$/d' "$1" > "$W/TermGlossary.kt"
cp "$HERE/GlossaryBench.kt" "$HERE/JsonShim.kt" "$W/"
java -Dfile.encoding=UTF-8 -cp "$CP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -nowarn -cp "$LIB" "$W"/*.kt -d "$W/out" 2>&1 | grep -v '^Picked up' || true
java -Dfile.encoding=UTF-8 -cp "$W/out:$LIB" GlossaryBenchKt "$ROOT/app/src/main/assets/lexicon/adult_lexicon.json" "$2" "$3" "$4" 2>&1 | grep -v '^Picked up' || true
rm -rf "$W"
