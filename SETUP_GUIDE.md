# Setup Guide / 安装指南

## Quick Start / 快速启动

### Prerequisites / 前置条件

- Java 17+, Maven 3.8+, Python 3.8+
- API Keys: Jina (embedding) + DeepSeek/Gemini (LLM)

### One-Click Start / 一键启动

Java app auto-starts Python service. / Java 应用会自动启动 Python 服务。

```bash
# Install Python deps first / 先安装 Python 依赖
cd python && pip install -r requirements.txt

# Configure API keys in application.yml, then run / 配置密钥后运行
mvn spring-boot:run
```

Success: `Started KnowledgeBaseApplication` → **http://localhost:8888**

### Manual Start / 手动启动

```bash
# Terminal 1: Python embedding service / Python 向量服务
cd python && python embedding_service.py
# Success: Running on http://127.0.0.1:5000

# Terminal 2: Java backend / Java 后端
mvn spring-boot:run
```

---

## How It Works / 工作原理

### Document Processing / 文档处理流程

1. **Upload** → Java receives file, saves to `uploads/`, status = `UPLOADED`
2. **Parse** → Apache POI extracts text from Word doc
3. **Chunk** → Split into 500-char blocks with 50-char overlap
4. **Embed** → Python calls Jina API (or local BGE-M3) to generate vectors
5. **Store** → Vectors + text saved to ChromaDB, status = `COMPLETED`

上传 → 解析 Word → 切片 → 向量化 → 存入 ChromaDB

### Q&A Flow (RAG) / 问答流程

1. **Query** → Python converts question to vector
2. **Search** → ChromaDB finds top-K similar chunks
3. **Prompt** → Java builds prompt with context + question
4. **Generate** → LLM (DeepSeek/Gemini/Ollama) generates answer
5. **Return** → Answer + source references

提问 → 向量检索 → 构建 Prompt → LLM 生成回答 → 返回结果

---

## Troubleshooting / 常见问题

### Python Environment Broken / Python 环境损坏

```
ModuleNotFoundError: No module named 'encodings'
```

**Fix**: Reinstall Python, check "Add to PATH".  
**解决**: 重装 Python，勾选添加到 PATH。

### Dependency Conflicts / 依赖冲突

```bash
# transformers too new / transformers 版本过新
pip install transformers==4.36.2

# huggingface-hub issue / huggingface-hub 问题
pip install huggingface-hub==0.23.0

# onnxruntime DLL error / onnxruntime DLL 错误
pip install onnxruntime==1.16.3
```

### Model Download Timeout / 模型下载超时

Add to `embedding_service.py`: / 添加到 `embedding_service.py`：

```python
import os
os.environ['HF_ENDPOINT'] = 'https://hf-mirror.com'
```

### Empty Sources in Response / 回答没有来源

- Check document status is `COMPLETED` / 确认文档状态为 `COMPLETED`
- Check Python logs for `Successfully stored X chunks` / 检查 Python 日志
- Restart both services after code changes / 修改代码后重启服务
