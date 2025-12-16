package com.ai.knowledge.service;

import com.ai.knowledge.config.AppConfig;
import com.ai.knowledge.model.TextChunk;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import okhttp3.*;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class PythonBridgeService {

    private final AppConfig appConfig;
    private final OkHttpClient httpClient = new OkHttpClient.Builder()
            .connectTimeout(60, TimeUnit.SECONDS)
            .readTimeout(300, TimeUnit.SECONDS)    // 5 minutes for large embedding operations
            .writeTimeout(60, TimeUnit.SECONDS)
            .build();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    /**
     * Call Python service to calculate embeddings and store chunks.
     * 调用 Python 服务计算向量并存储切片。
     *
     * @param chunks List of text chunks / 文本切片列表
     */
    public void storeChunksWithEmbeddings(List<TextChunk> chunks) throws IOException {
        log.info("Storing {} chunks with embeddings", chunks.size());
        
        // Prepare data for Python service
        // 准备发送给 Python 服务的数据
        List<String> texts = chunks.stream()
                .map(TextChunk::getContent)
                .collect(Collectors.toList());
        
        List<String> ids = chunks.stream()
                .map(TextChunk::getId)
                .collect(Collectors.toList());
        
        List<Map<String, Object>> metadatas = chunks.stream()
                .map(chunk -> {
                    Map<String, Object> meta = new HashMap<>();
                    meta.put("document_id", chunk.getDocumentId());
                    meta.put("library_id", chunk.getLibraryId());
                    meta.put("chunk_index", chunk.getChunkIndex());
                    return meta;
                })
                .collect(Collectors.toList());
        
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("texts", texts);
        requestBody.put("ids", ids);
        requestBody.put("metadatas", metadatas);
        
        // Send request to Python service
        // 发送请求到 Python 服务
        String json = objectMapper.writeValueAsString(requestBody);
        RequestBody body = RequestBody.create(json, JSON);
        
        Request request = new Request.Builder()
                .url(appConfig.getPython().getEmbeddingServiceUrl() + "/store")
                .post(body)
                .build();
        
        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("Failed to store chunks: " + response);
            }
            log.info("Successfully stored chunks in vector database");
        }
    }

    /**
     * Query Python service for similar chunks.
     * 查询 Python 服务获取相似切片。
     *
     * @param question User question / 用户问题
     * @param topK Number of chunks to retrieve / 召回切片数量
     * @param documentId Optional document ID filter / 可选的文档ID过滤
     * @return List of similar chunks / 相似切片列表
     */
    public List<Map<String, Object>> queryVectorDatabase(String question, int topK, String documentId, String libraryId) throws IOException {
        log.info("Querying vector database: question={}, topK={}, documentId={}, libraryId={}", question, topK, documentId, libraryId);
        
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("question", question);
        requestBody.put("top_k", topK);
        if (documentId != null && !documentId.isEmpty()) {
            requestBody.put("document_id", documentId);
        }
        if (libraryId != null && !libraryId.isEmpty()) {
            requestBody.put("library_id", libraryId);
        }
        
        String json = objectMapper.writeValueAsString(requestBody);
        RequestBody body = RequestBody.create(json, JSON);
        
        Request request = new Request.Builder()
                .url(appConfig.getPython().getEmbeddingServiceUrl() + "/query")
                .post(body)
                .build();
        
        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("Failed to query vector database: " + response);
            }
            
            String responseBody = response.body().string();
            JsonNode jsonNode = objectMapper.readTree(responseBody);
            
            return objectMapper.convertValue(
                    jsonNode.get("results"),
                    objectMapper.getTypeFactory().constructCollectionType(List.class, Map.class)
            );
        }
    }

    /**
     * Delete vectors by library ID.
     * 根据文档库ID删除向量。
     */
    public void deleteByLibrary(String libraryId) throws IOException {
        log.info("Deleting vectors for library: {}", libraryId);
        
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("library_id", libraryId);
        
        String json = objectMapper.writeValueAsString(requestBody);
        RequestBody body = RequestBody.create(json, JSON);
        
        Request request = new Request.Builder()
                .url(appConfig.getPython().getEmbeddingServiceUrl() + "/delete")
                .post(body)
                .build();
        
        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("Failed to delete vectors: " + response);
            }
            log.info("Successfully deleted vectors for library: {}", libraryId);
        }
    }

    /**
     * Delete vectors by document ID.
     * 根据文档ID删除向量。
     */
    public void deleteByDocument(String documentId) throws IOException {
        log.info("Deleting vectors for document: {}", documentId);
        
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("document_id", documentId);
        
        String json = objectMapper.writeValueAsString(requestBody);
        RequestBody body = RequestBody.create(json, JSON);
        
        Request request = new Request.Builder()
                .url(appConfig.getPython().getEmbeddingServiceUrl() + "/delete")
                .post(body)
                .build();
        
        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("Failed to delete vectors: " + response);
            }
            log.info("Successfully deleted vectors for document: {}", documentId);
        }
    }

    /**
     * Delete all vectors (global reset).
     * 删除所有向量（全局重置）。
     */
    public void deleteAll() throws IOException {
        log.info("Deleting all vectors");
        
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("delete_all", true);
        
        String json = objectMapper.writeValueAsString(requestBody);
        RequestBody body = RequestBody.create(json, JSON);
        
        Request request = new Request.Builder()
                .url(appConfig.getPython().getEmbeddingServiceUrl() + "/delete")
                .post(body)
                .build();
        
        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("Failed to delete all vectors: " + response);
            }
            log.info("Successfully deleted all vectors");
        }
    }
}
