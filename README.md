# AI Knowledge Base Assistant

基于 RAG（检索增强生成）的 AI 文档问答系统，支持上传 Word 文档并基于文档内容进行智能问答。

## 技术栈

### 后端
- **Java 17** + Spring Boot 3.2
- **Apache POI** - Word 文档解析
- **OkHttp** - HTTP 客户端

### AI 组件
- **Embedding 模型**（二选一）：
  - **Jina Embedding API**（推荐，免费 100 万 tokens/月）
  - **BGE-M3** 本地模型（需 4GB+ 内存）
- **ChromaDB** - 向量数据库
- **LLM 大模型**（多选）：
  - **DeepSeek**（推荐，便宜强大）
  - **Google Gemini**（免费额度）
  - **Ollama** 本地模型（Qwen2.5:7b）

## 前期准备

### 1. 环境要求
```
必需：
- Java JDK 17+
- Maven 3.8+
- Python 3.8+

可选（用于本地 LLM）：
- Ollama
```

### 2. 获取 API 密钥

| API | 用途 | 获取地址 | 免费额度 |
|-----|------|----------|----------|
| **Jina** | Embedding | https://jina.ai/embeddings/ | 100 万 tokens/月 |
| **DeepSeek** | LLM | https://platform.deepseek.com/ | 按量付费（很便宜） |
| **Gemini** | LLM | https://ai.google.dev/ | 每分钟 15 次 |

### 3. 安装 Python 依赖
```bash
cd python
pip install -r requirements.txt
```

### 4. 安装 Ollama（可选，本地 LLM）
```bash
# Windows: 下载安装包 https://ollama.com/download/windows
# 安装后拉取模型
ollama pull qwen2.5:7b
```

## 快速启动

### 方式一：自动启动（推荐）

Java 应用会自动启动 Python 服务，只需：

```bash
# 1. 配置 API 密钥（编辑 application.yml 或设置环境变量）
# 2. 启动应用
mvn spring-boot:run
```

服务运行在 **http://localhost:8888**

### 方式二：手动启动

```bash
# 终端 1：启动 Python Embedding 服务
cd python
python embedding_service.py
# 成功标志：Running on http://127.0.0.1:5000

# 终端 2：启动 Ollama（可选）
ollama serve

# 终端 3：启动 Java 后端
mvn spring-boot:run
# 成功标志：Started KnowledgeBaseApplication
```

## 配置说明

### Embedding 配置（二选一）

**方式 A：使用 Jina API（推荐，无需本地资源）**
```yaml
app:
  python:
    embedding:
      mode: api
      api-provider: jina
      api-url: https://api.jina.ai/v1/embeddings
      api-key: your-jina-api-key
      api-model: jina-embeddings-v3
```

**方式 B：使用本地 BGE-M3 模型（需 4GB+ 内存）**
```yaml
app:
  python:
    embedding:
      mode: local
      local-model: BAAI/bge-m3
```

### LLM 配置

```yaml
app:
  llm:
    default-provider: deepseek  # 可选: deepseek, gemini, ollama, openai
    
    deepseek:
      api-key: your-deepseek-api-key
      enabled: true
    
    gemini:
      api-key: your-gemini-api-key
      enabled: true
    
    ollama:
      model: qwen2.5:7b
      enabled: true
```