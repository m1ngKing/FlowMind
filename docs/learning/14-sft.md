# 第 14 阶段 · 让千问根据材料引用原句或拒答

第 13 阶段发现，问“续借后具体多给几天”时，检索能找到关于续借的条款。但“到期前三天可以申请”并没有给出延期天数。本实验直接提供两句话，要求助手从中选出一句能回答问题的原文。若两句都不够，就只回复“依据不足”。

## 一次实验的对照结果

在 RTX 4050 Laptop GPU 上分别加载 Qwen2.5-0.5B-Instruct 的 BF16 和 NF4 版本。每组训练结束后重新加载对应精度的基础模型，先生成测试答案，再从磁盘加载适配器，对完全相同的问题生成答案。

|设置|有依据时完全匹配|无依据时正确拒答|误拒有依据题|合计通过|
|---|---:|---:|---:|---:|
|BF16 原始|2/8|4/8|0|6/16|
|BF16 + LoRA|6/8|6/8|0|12/16|
|NF4 原始|1/8|0/8|0|1/16|
|NF4 + QLoRA|6/8|8/8|1|14/16|

[LoRA 训练记录和逐题回答](14/lora.json)与[QLoRA 训练记录和逐题回答](14/qlora.json)包含四轮损失、选中轮次、原模型和适配器输出。只去掉输出两端空白，额外解释、少字、漏句号和多复制一句都算错。比如“上门安装需要提前几天”回答“两天”信息正确，仍不符合逐字引用的要求。

补充核对时只忽略拒答末尾的句号、问号和感叹号。NF4 原模型的正确拒答从严格计分的 0/8 变为 3/8，误拒从 0 变为 1。QLoRA 的正确拒答仍为 8/8，误拒仍为 1。BF16 两组计数不变。该复核未参与选模，也未对自由改写的答案做语义评分。

- LoRA 在续借时长题输出“到期前三天”，混淆了办理窗口和延期时长。QLoRA 在该题正确拒答。
- QLoRA 错了两题。取书材料题多复制了一句保留期限，补开凭证题则在原文写明“请提供订单编号”时错误拒答。

测试集只有 8 对模拟题，前三对特意复用第 13 阶段暴露的图书馆问题类型。它们未参与本次梯度更新和选轮次，但属于已知难例。上述计数不代表开放式客服准确率，不能证明一种量化方式普遍更好。当前客服继续使用原有模型。

## 从代码理解训练

1. **构造监督样本**。[数据](../../training/sft/cases.tsv)每行包含两句材料、正确原句的编号和两道问题。第一题可以引用其中一句，第二题与主题相关却缺乏答案。[样本构造](../../training/sft/examples.py)按材料分组，共 32 道训练题、8 道验证题、16 道测试题。材料和问题均为公开模拟数据。模型输入没有正确句编号或问题类别。
2. **SFT**。用 Qwen 聊天模板编码系统要求和用户材料。将提示词和填充位置的标签设为 -100，只计算助手回答及结束标记的下一词交叉熵。这样模型通过上下文理解问题，损失只奖励目标输出。
3. **LoRA**。在 24 个注意力层的查询投影和数值投影上冻结原权重 W，学习低秩修正量 `ΔW = (α/r) BA`。秩 r 为 8，α 为 16，dropout 为 0.05。训练参数量为 `24 × 8 × [(896 + 896) + (896 + 128)] = 540672`。每份适配器权重约 2.07 MiB，需搭配对应底座使用。
4. **QLoRA**。bitsandbytes 将主要线性层存为 NF4，启用双重量化以压缩量化常数，矩阵运算使用 BF16。PEFT 更新低秩参数。激活、梯度及优化器状态仍需显存。
5. **选模**。[训练脚本](../../training/sft/finetune.py)固定种子 42，批量 2，AdamW 学习率 0.0002，梯度范数上限 1。两组分别训练 4 轮，各更新 64 次。按验证集完全匹配与正确拒答总数选轮次，打平时选验证损失较低者。使用贪心解码，最多生成 48 个 token。

|实验|选中轮次|训练批次耗时|峰值张量显存|
|---|---:|---:|---:|
|LoRA|4|18.32 秒|1616.3 MiB|
|QLoRA|2|26.07 秒|1110.8 MiB|

计时包含训练批次的前向、反向传播和参数更新，排除加载、验证和测试。显存取 PyTorch 从加载前至最后一轮训练批次结束的累计分配峰值，包含前几轮验证，不含 CUDA 上下文与系统保留。这台机器上 QLoRA 节省约 31.3% 峰值张量显存，耗时增加 7.75 秒。单次运行不能代表其他显卡或模型规模。

## 本机复现

在仓库根目录使用 Python 3.12 和支持 BF16 的 CUDA 显卡。本机复用了[第 13 阶段的 CUDA 环境](13-generalization.md)。新环境可在 PowerShell 中执行以下命令，使用独立虚拟环境。

```powershell
.venv/Scripts/python -m venv .local/sft-env
$python = ".local/sft-env/Scripts/python.exe"
& $python -m pip install torch==2.8.0 --index-url https://download.pytorch.org/whl/cu128
& $python -m pip install -r training/sft/requirements.txt
```

从[固定版本的 Qwen2.5-0.5B-Instruct](https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct/tree/7ae557604adf67be50417f59c2c2f167def9a775)取 config.json、generation_config.json、tokenizer_config.json、tokenizer.json 和 model.safetensors，放入 `.local/qwen14/`。运行前逐一检查 SHA-256。训练、验证和测试只读取本机文件。重跑会更新同名实验产物。

```powershell
& $python -X utf8 training/sft/test_sft.py
& $python -X utf8 training/sft/finetune.py lora
& $python -X utf8 training/sft/finetune.py qlora
& $python -X utf8 training/sft/check_reports.py .local/run14
& $python -X utf8 training/sft/ask.py qlora "会员卡可在前台领取。请随身携带身份证。" "会员卡的年费是多少？"
```

本机已安装的分目录环境可在新 PowerShell 会话中先设置如下变量，再执行上面的测试或单题命令。

```powershell
$python = ".local/train-env/Scripts/python.exe"
$env:PYTHONPATH = "$(Resolve-Path .local/cu13);$(Resolve-Path .local/sft14)"
```

没有显卡也可用 `python training/sft/check_reports.py` 从公开报告重新计算计数。权重留在 `.local/run14/lora/` 和 `.local/run14/qlora/`。适配器属于 0.5B 底座，不能直接装到当前客服的 1.5B GGUF 模型上。
