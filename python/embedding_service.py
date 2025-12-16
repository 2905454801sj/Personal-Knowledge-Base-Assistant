import os
import requests
from flask import Flask, request, jsonify
import chromadb
from chromadb.config import Settings
import logging

logging.basicConfig(level=logging.INFO)
logger = logging.getLogger(__name__)

app = Flask(__name__)

# ========== Embedding Mode Configuration ==========
# EMBEDDING_MODE: 'local' (default) or 'api'
# 嵌入模式配置：'local'（本地模型）或 'api'（调用线上API）
EMBEDDING_MODE = os.getenv('EMBEDDING_MODE', 'local').lower()

# API mode configuration
# API 模式配置
# Supported providers: openai, gemini
# 支持的提供商：openai（OpenAI兼容）、gemini（Google Gemini）
EMBEDDING_API_PROVIDER = os.getenv('EMBEDDING_API_PROVIDER', 'gemini')  # openai or gemini
EMBEDDING_API_URL = os.getenv('EMBEDDING_API_URL', 'https://generativelanguage.googleapis.com/v1beta/models')
EMBEDDING_API_KEY = os.getenv('EMBEDDING_API_KEY', '')
EMBEDDING_API_MODEL = os.getenv('EMBEDDING_API_MODEL', 'gemini-embedding-001')

# Local model configuration
# 本地模型配置
model = None
model_name_or_path = None

if EMBEDDING_MODE == 'local':
    from sentence_transformers import SentenceTransformer
    model_name_or_path = os.getenv('EMBEDDING_MODEL_NAME', 'BAAI/bge-m3')
    if os.path.exists('model_path.txt'):
        with open('model_path.txt', 'r') as f:
            local_path = f.read().strip()
            if os.path.exists(local_path):
                model_name_or_path = local_path
                logger.info(f"Using local model path: {model_name_or_path}")
    model = SentenceTransformer(model_name_or_path)
    logger.info(f"Loaded local embedding model: {model_name_or_path}")
else:
    logger.info(f"Using embedding API mode: {EMBEDDING_API_URL}, model: {EMBEDDING_API_MODEL}")


def get_embeddings(texts):
    """
    Get embeddings for a list of texts using either local model or API.
    使用本地模型或 API 获取文本的向量表示。
    """
    if EMBEDDING_MODE == 'local':
        return model.encode(texts).tolist()
    elif EMBEDDING_API_PROVIDER == 'gemini':
        return get_gemini_embeddings(texts)
    elif EMBEDDING_API_PROVIDER == 'jina':
        return get_jina_embeddings(texts)
    else:
        return get_openai_embeddings(texts)


def get_gemini_embeddings(texts):
    """
    Get embeddings using Google Gemini API.
    使用 Google Gemini API 获取向量。
    """
    # Gemini embedding API: POST /v1beta/models/{model}:batchEmbedContents
    url = f"{EMBEDDING_API_URL}/{EMBEDDING_API_MODEL}:batchEmbedContents?key={EMBEDDING_API_KEY}"
    
    # Build requests array
    requests_list = []
    for text in texts:
        requests_list.append({
            "model": f"models/{EMBEDDING_API_MODEL}",
            "content": {"parts": [{"text": text}]}
        })
    
    payload = {"requests": requests_list}
    
    response = requests.post(url, json=payload, timeout=120)
    response.raise_for_status()
    result = response.json()
    
    # Extract embeddings from response
    embeddings = []
    for item in result.get('embeddings', []):
        embeddings.append(item['values'])
    
    return embeddings


def get_openai_embeddings(texts):
    """
    Get embeddings using OpenAI-compatible API.
    使用 OpenAI 兼容 API 获取向量。
    """
    headers = {
        'Authorization': f'Bearer {EMBEDDING_API_KEY}',
        'Content-Type': 'application/json'
    }
    payload = {
        'model': EMBEDDING_API_MODEL,
        'input': texts
    }
    response = requests.post(EMBEDDING_API_URL, headers=headers, json=payload, timeout=60)
    response.raise_for_status()
    result = response.json()
    # Sort by index to ensure order matches input
    data = sorted(result['data'], key=lambda x: x['index'])
    return [item['embedding'] for item in data]


def get_jina_embeddings(texts):
    """
    Get embeddings using Jina AI API (free tier: 1M tokens/month).
    使用 Jina AI API 获取向量（免费额度：100万 tokens/月）。
    https://jina.ai/embeddings/
    """
    headers = {
        'Authorization': f'Bearer {EMBEDDING_API_KEY}',
        'Content-Type': 'application/json'
    }
    payload = {
        'model': EMBEDDING_API_MODEL,  # jina-embeddings-v3
        'input': texts,
        'task': 'retrieval.passage'  # Optimized for document retrieval
    }
    response = requests.post(EMBEDDING_API_URL, headers=headers, json=payload, timeout=120)
    response.raise_for_status()
    result = response.json()
    # Sort by index to ensure order matches input
    data = sorted(result['data'], key=lambda x: x['index'])
    return [item['embedding'] for item in data]

# Initialize ChromaDB client
# 初始化 ChromaDB 向量数据库客户端
# Use PersistentClient to ensure data is saved to disk / 使用 PersistentClient 确保数据保存到磁盘
# Explicitly disable anonymized telemetry to avoid posthog errors
chroma_client = chromadb.PersistentClient(
    path="./chroma_db",
    settings=Settings(anonymized_telemetry=False)
)

# Get expected embedding dimension from model
# 获取模型的向量维度
expected_dim = None
if EMBEDDING_MODE == 'local' and model is not None:
    test_embedding = model.encode(["test"])
    expected_dim = len(test_embedding[0])
    logger.info(f"Expected embedding dimension: {expected_dim}")

# Get or create collection, recreate if dimension mismatch
# 获取或创建向量集合，如果维度不匹配则重建
def get_or_recreate_collection():
    global expected_dim
    try:
        col = chroma_client.get_collection(name="documents")
        # Check if collection has data and verify dimension
        # 检查集合是否有数据并验证维度
        if col.count() > 0:
            sample = col.peek(limit=1)
            if sample['embeddings'] and len(sample['embeddings']) > 0:
                existing_dim = len(sample['embeddings'][0])
                if expected_dim and existing_dim != expected_dim:
                    logger.warning(f"Dimension mismatch: existing={existing_dim}, expected={expected_dim}. Recreating collection.")
                    chroma_client.delete_collection(name="documents")
                    return chroma_client.create_collection(
                        name="documents",
                        metadata={"hnsw:space": "cosine"}
                    )
        return col
    except Exception:
        return chroma_client.get_or_create_collection(
            name="documents",
            metadata={"hnsw:space": "cosine"}
        )

collection = get_or_recreate_collection()
logger.info("ChromaDB collection initialized")


@app.route('/health', methods=['GET'])
def health():
    """
    Health check endpoint
    健康检查接口
    """
    if EMBEDDING_MODE == 'local':
        return jsonify({"status": "healthy", "mode": "local", "model": str(model_name_or_path)})
    else:
        return jsonify({"status": "healthy", "mode": "api", "api_url": EMBEDDING_API_URL, "model": EMBEDDING_API_MODEL})


@app.route('/store', methods=['POST'])
def store_embeddings():
    """
    Store document chunks with their embeddings in ChromaDB.
    接收文档切片，计算向量并存储到 ChromaDB 数据库。
    """
    try:
        data = request.json
        texts = data['texts']
        ids = data['ids']
        metadatas = data.get('metadatas', [{}] * len(texts))
        
        # Normalize metadata types to improve filter stability
        # 规范化元数据类型，避免后续 where 过滤因类型不一致导致召回为 0
        normalized_metadatas = []
        for meta in metadatas:
            m = dict(meta) if meta is not None else {}
            if 'library_id' in m and m['library_id'] is not None:
                m['library_id'] = str(m['library_id'])
            if 'document_id' in m and m['document_id'] is not None:
                m['document_id'] = str(m['document_id'])
            normalized_metadatas.append(m)
        
        logger.info(f"Storing {len(texts)} chunks")
        
        # Calculate embeddings for texts
        # 计算文本的向量表示
        embeddings = get_embeddings(texts)
        
        # Store in Vector DB
        # 存入向量数据库
        collection.add(
            embeddings=embeddings,
            documents=texts,
            ids=ids,
            metadatas=normalized_metadatas
        )
        
        logger.info(f"Successfully stored {len(texts)} chunks")
        return jsonify({"success": True, "count": len(texts)})
        
    except Exception as e:
        logger.error(f"Error storing embeddings: {str(e)}")
        return jsonify({"error": str(e)}), 500


@app.route('/query', methods=['POST'])
def query_embeddings():
    """
    Query relevant chunks based on the question.
    根据问题查询相关的文档切片。
    """
    try:
        data = request.json
        question = data['question']
        top_k = data.get('top_k', 5)
        document_id = data.get('document_id')
        library_id = data.get('library_id')
        
        logger.info(f"Querying: {question}, top_k={top_k}, document_id={document_id}, library_id={library_id}")
        
        # Calculate embedding for the question
        # 计算问题的向量表示
        question_embedding = get_embeddings([question])
        
        # Build filter based on document_id and/or library_id
        # 根据文档ID和/或文档库ID构建过滤条件
        where_filter = None
        library_filter = None
        if library_id is not None and library_id != "":
            # Be tolerant to historical metadata type differences: string vs int
            lib_str = str(library_id)
            lib_conditions = [{"library_id": lib_str}]
            if lib_str.isdigit():
                try:
                    lib_conditions.append({"library_id": int(lib_str)})
                except Exception:
                    pass
            library_filter = lib_conditions[0] if len(lib_conditions) == 1 else {"$or": lib_conditions}

        if document_id and library_filter:
            where_filter = {"$and": [{"document_id": str(document_id)}, library_filter]}
        elif document_id:
            where_filter = {"document_id": str(document_id)}
        elif library_filter:
            where_filter = library_filter
        
        # Search in Vector DB
        # 在向量数据库中搜索
        results = collection.query(
            query_embeddings=question_embedding,
            n_results=top_k,
            where=where_filter
        )
        
        formatted_results = []
        for i in range(len(results['ids'][0])):
            formatted_results.append({
                "id": results['ids'][0][i],
                "content": results['documents'][0][i],
                "similarity": 1 - results['distances'][0][i],
                "document_id": results['metadatas'][0][i].get('document_id'),
                "library_id": results['metadatas'][0][i].get('library_id'),
                "chunk_index": results['metadatas'][0][i].get('chunk_index')
            })
        
        logger.info(f"Found {len(formatted_results)} results")
        return jsonify({"results": formatted_results})
        
    except Exception as e:
        logger.error(f"Error querying embeddings: {str(e)}")
        return jsonify({"error": str(e)}), 500


@app.route('/delete', methods=['POST'])
def delete_embeddings():
    """
    Delete embeddings by document_id, library_id, or all.
    根据文档ID、文档库ID或全部删除向量。
    """
    try:
        data = request.json
        document_id = data.get('document_id')
        library_id = data.get('library_id')
        delete_all = data.get('delete_all', False)
        
        if delete_all:
            # Delete all vectors by recreating the collection
            # 通过重建集合删除所有向量
            global collection
            chroma_client.delete_collection(name="documents")
            collection = chroma_client.get_or_create_collection(
                name="documents",
                metadata={"hnsw:space": "cosine"}
            )
            logger.info("Deleted all vectors")
            return jsonify({"success": True, "message": "All vectors deleted"})
        
        # Build where filter
        where_filter = None
        if document_id:
            where_filter = {"document_id": document_id}
        elif library_id:
            where_filter = {"library_id": library_id}
        else:
            return jsonify({"error": "Must provide document_id, library_id, or delete_all"}), 400
        
        # Get IDs to delete
        # 获取要删除的ID
        results = collection.get(where=where_filter)
        ids_to_delete = results['ids']
        
        if ids_to_delete:
            collection.delete(ids=ids_to_delete)
            logger.info(f"Deleted {len(ids_to_delete)} vectors")
            return jsonify({"success": True, "count": len(ids_to_delete)})
        else:
            logger.info("No vectors found to delete")
            return jsonify({"success": True, "count": 0})
        
    except Exception as e:
        logger.error(f"Error deleting embeddings: {str(e)}")
        return jsonify({"error": str(e)}), 500


@app.route('/stats', methods=['GET'])
def get_stats():
    """
    Get vector database statistics.
    获取向量数据库统计信息。
    """
    try:
        count = collection.count()
        return jsonify({"total_vectors": count})
    except Exception as e:
        logger.error(f"Error getting stats: {str(e)}")
        return jsonify({"error": str(e)}), 500


if __name__ == '__main__':
    app.run(host='0.0.0.0', port=5000, debug=False)
