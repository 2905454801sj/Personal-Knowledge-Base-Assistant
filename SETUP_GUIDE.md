# 项目快速启动与原理详解

本文档包含三部分：
1. **极简启动指南**：如何快速运行项目
2. **核心原理详解**：文档上传与问答的后台详细执行流程
3. **常见安装大坑与解决方案**：Windows 环境下必读避坑指南

---

## 第一部分：极简启动指南

### 前置条件

| 组件 | 版本要求 | 说明 |
|------|----------|------|
| Java JDK | 17+ | 必需 |
| Maven | 3.8+ | 必需 |
| Python | 3.8+ | 必需 |
| Ollama | 最新版 | 可选（本地 LLM） |

### API 密钥准备

| API | 用途 | 获取地址 |
|-----|------|----------|
| **Jina** | Embedding（推荐） | https://jina.ai/embeddings/ |
| **DeepSeek** | LLM（推荐） | https://platform.deepseek.com/ |
| **Gemini** | LLM（备选） | https://ai.google.dev/ |

### 方式一：一键启动（推荐）

Java 应用会自动启动 Python 服务：

```powershell
# 进入项目根目录
cd d:\private\PersonalKnowledgeBaseAssistant

# 编译并启动（首次需要下载依赖）
mvn spring-boot:run
```

*成功标志*：看到 `Started KnowledgeBaseApplication in ... seconds`

服务地址：**http://localhost:8888**

### 方式二：手动分步启动

#### 1. 启动 Python 向量服务
```powershell
# 打开第 1 个终端
cd d:\private\PersonalKnowledgeBaseAssistant\python
python embedding_service.py
```
*成功标志*：`* Running on http://127.0.0.1:5000`

#### 2. 启动 Ollama（可选，本地 LLM）
```powershell
# 打开第 2 个终端
ollama serve
```
*成功标志*：`Listening on 127.0.0.1:11434`

#### 3. 启动 Java 后端
```powershell
# 打开第 3 个终端
cd d:\private\PersonalKnowledgeBaseAssistant
mvn spring-boot:run
```
*成功标志*：`Started KnowledgeBaseApplication in ... seconds`

---

## 第二部分：核心流程详解

### 流程一：文档上传与处理流程

当你在前端或通过 API 上传一个 `.docx` 文件时，后台发生了什么？

#### 1. 接收与存储 (Java层)
*   **入口**：`DocumentController.uploadDocument`
*   **动作**：
    1.  接收 `MultipartFile` 文件流。
    2.  生成唯一的 `UUID` 作为 `documentId`。
    3.  将原始文件完整保存到本地磁盘目录（默认为 `uploads/`）。
    4.  在内存数据库中记录文档元数据（文件名、路径、上传时间），状态标记为 `UPLOADED`。

#### 2. 异步解析 (Java层)
*   **入口**：`DocumentController.processDocument` (触发异步任务) -> `DocumentService.processDocument`
*   **动作**：
    1.  **解析 (Parsing)**：调用 `DocumentParserService` 使用 **Apache POI** 读取 Word 文档，提取所有段落和表格中的纯文本。
    2.  **切片 (Chunking)**：调用 `TextChunkerService` 将长文本切分为小块（Chunk）。
        *   *配置*：默认每块 500 字符，重叠 50 字符（防止上下文丢失）。
        *   *目的*：向量模型有长度限制，且小块内容检索更精准。

#### 3. 向量化与入库 (跨语言交互)
*   **桥接**：`PythonBridgeService` 将切好的文本块（List<TextChunk>）发送给 Python 服务。
*   **Python 处理** (`embedding_service.py` -> `/store` 接口)：
    1.  **Embedding**：
        - **API 模式**：调用 Jina/Gemini API 生成向量（推荐，无需本地资源）
        - **本地模式**：使用 BGE-M3 模型生成 1024 维向量（需 4GB+ 内存）
    2.  **存储**：将 `向量` + `原始文本` + `元数据(document_id)` 一起存入 **ChromaDB** 向量数据库。
*   **完成**：Java 收到成功响应后，将文档状态更新为 `COMPLETED`。

---

### 流程二：智能问答 (RAG) 流程

当你提问 "这个文档讲了什么？" 时，后台发生了什么？

#### 1. 向量检索 (Java -> Python)
*   **入口**：`DocumentController.query` -> `DocumentService.queryDocuments`
*   **动作**：
    1.  Java 将用户的自然语言问题发送给 Python 服务 (`/query` 接口)。
    2.  Python 服务实时计算“问题”的向量。
    3.  **相似度搜索**：在 ChromaDB 中计算“问题向量”与所有“文档块向量”的余弦相似度。
    4.  **召回**：返回相似度最高的 Top-K（默认5个）文本块作为**参考上下文 (Context)**。

#### 2. 构建提示词 (Prompt Engineering)
*   **动作**：`LlmService` 将检索到的片段组装成 Prompt。
*   **模板格式**：
    ```text
    你是一个AI助手。请基于以下上下文回答问题。

    上下文：
    [片段1的内容...]
    [片段2的内容...]
    ...

    问题：用户的问题
    回答：
    ```

#### 3. 大模型生成 (Java -> LLM)
*   **动作**：将完整的 Prompt 发送给 LLM。
*   **LLM 选择**（可通过 `provider` 参数动态切换）：
    *   **DeepSeek（推荐）**：调用 DeepSeek API，便宜且强大
    *   **Gemini**：调用 Google Gemini API
    *   **Ollama**：调用本地模型（如 qwen2.5:7b）
    *   **OpenAI**：调用 OpenAI 兼容 API
*   **温度参数**：可通过 `temperature` 参数控制生成随机性（0.0-2.0）
*   **结果**：LLM 阅读上下文后生成的自然语言回答。

#### 4. 响应返回
*   最终返回给用户的数据包含：
    *   **answer**: AI 生成的回答。
    *   **sources**: 引用了哪些文档片段（包含文件名、相似度得分），用于展示来源。

---

## 第三部分：常见安装大坑与解决方案 (Troubleshooting)

在Windows环境下部署时，可能会遇到以下5个经典问题，请对号入座：

### 1. 🐍 Python环境彻底损坏
**现象**：运行 `python` 或 `pip` 时报错：
```
ModuleNotFoundError: No module named 'encodings'
Fatal Python error: init_fs_encoding: failed to get the Python codec
```
**原因**：Python安装不完整或核心库丢失。
**解决**：
1. 彻底卸载现有Python。
2. 删除残留目录 `C:\Users\用户名\AppData\Local\Programs\Python`。
3. **重装时必须勾选**：
   - [x] `Add Python.exe to PATH`
   - [x] `Use admin privileges when installing py.exe`

### 2. 💥 依赖冲突：Transformers 与 Torch
**现象**：
```
AttributeError: module 'torch.utils._pytree' has no attribute 'register_pytree_node'
```
**原因**：`transformers` 版本过新(4.57+)，与 `torch` 2.1.2 不兼容。
**解决**：降级 transformers。
```powershell
pip install transformers==4.36.2
```

### 3. 📉 依赖冲突：HuggingFace Hub
**现象**：
```
ImportError: cannot import name 'cached_download' from 'huggingface_hub'
```
**原因**：`sentence-transformers` 2.2.2 需要旧版 hub 库。
**解决**：降级 huggingface-hub。
```powershell
pip install huggingface-hub==0.23.0
```

### 4. 🧩 Windows DLL 加载失败 (OnnxRuntime)
**现象**：
```
ImportError: DLL load failed while importing onnxruntime_pybind11_state
```
**原因**：最新版 `onnxruntime` (1.17+) 在部分 Windows 系统上缺 C++ 库支持。
**解决**：锁定使用稳定版本。
```powershell
pip install onnxruntime==1.16.3
```

### 5. 🌐 模型下载慢/超时 (Model Download Issues)
**现象**：
```
urllib3.exceptions.ConnectTimeoutError: Connection to huggingface.co timed out
```
**原因**：国内网络无法连接 HuggingFace。

**解决方案 A：使用 HF 镜像（代码修改）**
在 `python/embedding_service.py` 第一行添加：
```python
import os
os.environ['HF_ENDPOINT'] = 'https://hf-mirror.com'
```

**解决方案 B：使用 ModelScope 极速下载（推荐）**
如果镜像仍然慢，使用阿里魔搭社区（ModelScope）下载。
1. 安装库：`pip install modelscope`
2. 运行下载脚本：
   ```python
   # 创建 download.py 并运行
   from modelscope import snapshot_download
   model_dir = snapshot_download('sentence-transformers/all-MiniLM-L6-v2')
   print(f"Model downloaded to: {model_dir}")
   ```
3. 修改代码加载本地路径：
   ```python
   # embedding_service.py
   model_path = "上面打印的路径" 
   model = SentenceTransformer(model_path)
   ```

### 6. 😶 只有回答没有来源 (Empty Sources)
**现象**：
```json
"answer": "您提供的上下文中并没有提到...",
"sources": []
```
**原因**：
1. **处理未完成**：文档还在 `PROCESSING` 状态（向量化需要时间），你就发起了提问。
2. **文档内容为空**：上传的 Word 文档可能只有图片，无法提取文字。
3. **Java代码未更新**：如果你修改了代码但没有重启 `mvn spring-boot:run`。

**解决**：
1. **检查状态**：访问 `http://localhost:8080/api/documents/{documentId}`，确保状态为 `COMPLETED`。
2. **看日志**：检查 Python 终端是否有 `Successfully stored X chunks` 的日志。
3. **重启服务**：确保 Java 和 Python 服务都已重启加载最新代码。
