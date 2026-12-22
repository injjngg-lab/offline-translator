# 新词中文例句：Kokoro 合成 → SenseVoice 识别 → 看新词有没有认对、纠错后认对多少（本机临时跑，结果另存）
import json,os,sys,time,wave,numpy as np,sherpa_onnx as so
# 模型目录用环境变量给（不写本机路径）
MD=os.environ.get("MODELS_DIR","models")
K=os.path.join(MD,"kokoro-multi-lang-v1_1")+"/"; S=os.path.join(MD,"sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17")+"/"
tts=so.OfflineTts(so.OfflineTtsConfig(model=so.OfflineTtsModelConfig(kokoro=so.OfflineTtsKokoroModelConfig(
    model=K+"model.onnx",voices=K+"voices.bin",tokens=K+"tokens.txt",data_dir=K+"espeak-ng-data",dict_dir=K+"dict",
    lexicon=K+"lexicon-us-en.txt,"+K+"lexicon-zh.txt"),num_threads=4),rule_fsts=K+"phone-zh.fst,"+K+"date-zh.fst,"+K+"number-zh.fst"))
rec=so.OfflineRecognizer.from_sense_voice(model=S+"model.int8.onnx",tokens=S+"tokens.txt",num_threads=4,language="zh",use_itn=True)
cases=[json.loads(l) for l in open(sys.argv[1])]
seen=set(); out=open(sys.argv[2],"w")
for c in cases:
    if c["src_lang"]!="zh" or c.get("neg") or c["src"] in seen: continue
    seen.add(c["src"])
    sid=[47,50,55,60,70,80,90,99][len(seen)%8]
    a=tts.generate(c["src"],sid=sid,speed=1.0)
    st=rec.create_stream(); st.accept_waveform(a.sample_rate,np.array(a.samples,dtype=np.float32)); rec.decode_stream(st)
    out.write(json.dumps({"entry":c["entry"],"src":c["src"],"hyp":st.result.text},ensure_ascii=False)+"\n"); out.flush()
