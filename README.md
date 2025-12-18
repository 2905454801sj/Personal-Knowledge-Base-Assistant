# AI Knowledge Base Assistant

A personal RAG-based document Q&A system. Upload Word docs, ask questions, get AI-powered answers.

一个基于 RAG 的个人文档问答系统。上传 Word 文档，提问，获取 AI 回答。

## Tech Stack / 技术栈

- **Backend**: Java 17 + Spring Boot 3.2
- **Embedding**: Jina API (free tier) or local BGE-M3
- **Vector DB**: ChromaDB
- **LLM**: DeepSeek / Gemini / Ollama

## Quick Start / 快速开始

### Prerequisites / 前置条件

- Java 17+, Maven 3.8+, Python 3.8+
- API keys: [Jina](https://jina.ai/embeddings/) (embedding) + [DeepSeek](https://platform.deepseek.com/) or [Gemini](https://ai.google.dev/) (LLM)

### Install & Run / 安装运行

```bash
# Install Python deps / 安装 Python 依赖
cd python && pip install -r requirements.txt

# Configure API keys in application.yml, then run / 配置 API 密钥后运行
mvn spring-boot:run
```

Server runs at **http://localhost:8888**

## Configuration / 配置

Edit `application.yml`:

```yaml
app:
  python:
    embedding:
      mode: api                    # or 'local' for BGE-M3
      api-key: your-jina-key
  llm:
    default-provider: deepseek     # or gemini, ollama
    deepseek:
      api-key: your-deepseek-key
```

## API Examples / 接口示例

```bash
# Health check / 健康检查
curl http://localhost:8888/api/system/health

# Create library / 创建文档库
curl -X POST http://localhost:8888/api/libraries \
  -H "Content-Type: application/json" \
  -d '{"name": "My Docs"}'

# Upload document / 上传文档
curl -X POST http://localhost:8888/api/documents/upload \
  -F "file=@doc.docx" -F "libraryId=<library-id>"

# Process document / 处理文档
curl -X POST http://localhost:8888/api/documents/<doc-id>/process

# Ask question / 提问
curl -X POST http://localhost:8888/api/documents/query \
  -H "Content-Type: application/json" \
  -d '{"question": "What is this about?"}'
```

## Project Structure / 项目结构

```
├── src/main/java/com/ai/knowledge/   # Java backend
├── python/                           # Embedding service
└── pom.xml
```

## Docs / 文档

- [Setup Guide / 安装指南](SETUP_GUIDE.md)
- [AWS Deployment / AWS 部署](AWS_DEPLOYMENT.md)

## Developer

孙杰(Jason)