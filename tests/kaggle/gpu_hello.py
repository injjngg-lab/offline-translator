# Kaggle GPU 自检：在 Kaggle 笔记本里跑，打印显卡信息和一次矩阵乘耗时。
import subprocess, time
print(subprocess.run(["nvidia-smi"], capture_output=True, text=True).stdout)
try:
    import torch
    print("torch", torch.__version__, "cuda", torch.cuda.is_available())
    if torch.cuda.is_available():
        print("gpu", torch.cuda.get_device_name(0), "count", torch.cuda.device_count())
        a = torch.randn(4096, 4096, device="cuda"); torch.cuda.synchronize(); t = time.time()
        for _ in range(20): b = a @ a
        torch.cuda.synchronize(); print("matmul20 %.3fs" % (time.time() - t))
except Exception as e:
    print("torch error", e)
