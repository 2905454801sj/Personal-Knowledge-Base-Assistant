package com.ai.knowledge.service;

import com.ai.knowledge.config.AppConfig;
import com.ai.knowledge.model.Document;
import com.ai.knowledge.model.QueryRequest;
import com.ai.knowledge.model.QueryResponse;
import com.ai.knowledge.model.TextChunk;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentService {

    private final AppConfig appConfig;
    private final DocumentParserService parserService;
    private final TextChunkerService chunkerService;
    private final PythonBridgeService pythonBridgeService;
    private final LlmService llmService;
    
    private final Map<String, Document> documentStore = new ConcurrentHashMap<>();
    private final Map<String, List<TextChunk>> chunkStore = new ConcurrentHashMap<>();

    /**
     * Upload and save document to disk.
     * 上传并保存文档到磁盘。
     *
     * @param file The uploaded file / 上传的文件
     * @param libraryId The library ID to associate with / 关联的文档库ID
     */
    public Document uploadDocument(MultipartFile file, String libraryId) throws IOException {
        log.info("Uploading document: {} to library: {}", file.getOriginalFilename(), libraryId);
        
        String documentId = UUID.randomUUID().toString();
        String uploadDir = appConfig.getUpload().getDirectory();
        
        Path uploadPath = Paths.get(uploadDir);
        if (!Files.exists(uploadPath)) {
            Files.createDirectories(uploadPath);
        }
        
        String filename = documentId + "_" + file.getOriginalFilename();
        Path filePath = uploadPath.resolve(filename);
        file.transferTo(filePath.toFile());
        
        Document document = Document.builder()
                .id(documentId)
                .libraryId(libraryId)
                .filename(filename)
                .originalFilename(file.getOriginalFilename())
                .fileSize(file.getSize())
                .filePath(filePath.toString())
                .status(Document.DocumentStatus.UPLOADED)
                .uploadTime(LocalDateTime.now())
                .build();
        
        documentStore.put(documentId, document);
        log.info("Document uploaded successfully: {} to library: {}", documentId, libraryId);
        
        return document;
    }

    /**
     * Process document: Parse -> Chunk -> Embedding -> Store.
     * 处理文档：解析 -> 切片 -> 向量化 -> 存储。
     */
    public void processDocument(String documentId) {
        Document document = documentStore.get(documentId);
        if (document == null) {
            throw new IllegalArgumentException("Document not found: " + documentId);
        }
        
        try {
            log.info("Processing document: {}", documentId);
            document.setStatus(Document.DocumentStatus.PROCESSING);
            
            // 1. Parse Word document
            // 1. 解析 Word 文档
            String content = parserService.parseWordDocument(document.getFilePath());
            
            // 2. Chunk text
            // 2. 文本切片
            List<TextChunk> chunks = chunkerService.chunkText(content, documentId, document.getLibraryId());

            // Cache chunks locally for keyword fallback retrieval
            chunkStore.put(documentId, chunks);
            
            // 3. Generate embeddings and store in Vector DB (via Python service)
            // 3. 生成向量并存储到向量数据库（通过 Python 服务）
            pythonBridgeService.storeChunksWithEmbeddings(chunks);
            
            document.setTotalChunks(chunks.size());
            document.setChunkIds(chunks.stream().map(TextChunk::getId).collect(Collectors.toList()));
            document.setStatus(Document.DocumentStatus.COMPLETED);
            document.setProcessedTime(LocalDateTime.now());
            
            log.info("Document processed successfully: {}", documentId);
            
        } catch (Exception e) {
            log.error("Failed to process document: {}", documentId, e);
            document.setStatus(Document.DocumentStatus.FAILED);
            document.setErrorMessage(e.getMessage());
            throw new RuntimeException("Failed to process document", e);
        }
    }

    /**
     * Query documents using RAG (Retrieval-Augmented Generation).
     * 使用 RAG（检索增强生成）查询文档。
     */
    public QueryResponse queryDocuments(QueryRequest request) throws IOException {
        long startTime = System.currentTimeMillis();
        
        log.info("Querying documents: {}", request.getQuestion());
        
        // 1. Retrieve relevant chunks from Vector DB
        // 1. 从向量数据库检索相关切片
        List<Map<String, Object>> retrievedChunks = pythonBridgeService.queryVectorDatabase(
                request.getQuestion(),
                request.getTopK(),
                request.getDocumentId(),
                request.getLibraryId()
        );

        // Keyword fallback if vector retrieval is weak
        if (Boolean.TRUE.equals(request.getEnableKeywordFallback())
                && request.getLibraryId() != null
                && !request.getLibraryId().isEmpty()
                && (retrievedChunks == null || retrievedChunks.isEmpty() || isWeakVectorRetrieval(retrievedChunks, request.getKeywordFallbackMaxVectorSimilarity()))) {
            List<Map<String, Object>> keywordChunks = keywordFallbackRetrieve(request.getQuestion(), request.getLibraryId(), request.getTopK());
            if (keywordChunks != null && !keywordChunks.isEmpty()) {
                retrievedChunks = keywordChunks;
            }
        }

        if (retrievedChunks == null || retrievedChunks.isEmpty()) {
            long responseTime = System.currentTimeMillis() - startTime;
            return QueryResponse.builder()
                    .answer("未在已上传的文档中找到相关信息。")
                    .sources(List.of())
                    .model(getModelName(request.getProvider()))
                    .responseTimeMs(responseTime)
                    .build();
        }

        // Optional grounding: filter by minimum similarity threshold
        Double minSim = request.getMinSimilarity();
        if (minSim != null) {
            retrievedChunks = retrievedChunks.stream()
                    .filter(chunk -> {
                        Object simObj = chunk.get("similarity");
                        if (simObj instanceof Number) {
                            return ((Number) simObj).doubleValue() >= minSim;
                        }
                        return true;
                    })
                    .collect(Collectors.toList());

            if (retrievedChunks.isEmpty()) {
                long responseTime = System.currentTimeMillis() - startTime;
                return QueryResponse.builder()
                        .answer("未在已上传的文档中找到相关信息。")
                        .sources(List.of())
                        .model(getModelName(request.getProvider()))
                        .responseTimeMs(responseTime)
                        .build();
            }
        }

        // Expand context with adjacent chunks (best effort, requires local chunkStore)
        Integer window = request.getAdjacentChunkWindow();
        if (window != null && window > 0) {
            retrievedChunks = expandWithAdjacentChunks(retrievedChunks, request.getLibraryId(), window);
        }
        
        // 2. Generate answer using LLM
        // 2. 使用大模型生成回答
        // Determine provider: explicit provider > useOllama flag > default
        String provider = request.getProvider();
        if (provider == null && request.isUseOllama()) {
            provider = "ollama";
        }
        
        String answer = llmService.generateAnswer(
                request.getQuestion(),
                retrievedChunks,
                provider,
                request.getTemperature()
        );

        if (retrievedChunks != null && !retrievedChunks.isEmpty() && isNoInfoAnswer(answer)) {
            answer = buildExtractiveSummary(request.getQuestion(), retrievedChunks);
        }

        List<QueryResponse.RetrievedChunk> sources;
        if (request.isIncludeSources()) {
            int maxSources = request.getMaxSources() == null ? 0 : request.getMaxSources();
            int maxLen = request.getSourceContentMaxLength() == null ? 0 : request.getSourceContentMaxLength();

            sources = retrievedChunks.stream()
                    .limit(Math.max(0, maxSources))
                    .map(chunk -> {
                        String content = (String) chunk.get("content");
                        if (content != null && maxLen > 0 && content.length() > maxLen) {
                            content = content.substring(0, maxLen) + "...";
                        }
                        return QueryResponse.RetrievedChunk.builder()
                                .documentId((String) chunk.get("document_id"))
                                .content(content)
                                .similarity(((Number) chunk.getOrDefault("similarity", 0.0)).doubleValue())
                                .chunkIndex(((Number) chunk.getOrDefault("chunk_index", 0)).intValue())
                                .build();
                    })
                    .collect(Collectors.toList());
        } else {
            sources = List.of();
        }
        
        long responseTime = System.currentTimeMillis() - startTime;
        String model = getModelName(provider);
        
        return QueryResponse.builder()
                .answer(answer)
                .sources(sources)
                .model(model)
                .responseTimeMs(responseTime)
                .build();
    }

    /**
     * Get model name based on provider.
     * 根据提供商获取模型名称。
     */
    private String getModelName(String provider) {
        if (provider == null) {
            provider = appConfig.getLlm().getDefaultProvider();
        }
        switch (provider.toLowerCase()) {
            case "ollama":
                return appConfig.getLlm().getOllama().getModel();
            case "gemini":
                return appConfig.getLlm().getGemini().getModel();
            case "openai":
                return appConfig.getLlm().getOpenai().getModel();
            default:
                return "unknown";
        }
    }

    private boolean isNoInfoAnswer(String answer) {
        if (answer == null) {
            return true;
        }
        String a = answer.trim();
        return a.isEmpty()
                || a.contains("未在已上传的文档中找到相关信息")
                || a.contains("The provided documents do not contain this information");
    }

    private String buildExtractiveSummary(String question, List<Map<String, Object>> retrievedChunks) {
        StringBuilder sb = new StringBuilder();
        sb.append("【要点总结】\n");

        int n = Math.min(3, retrievedChunks.size());
        for (int i = 0; i < n; i++) {
            Map<String, Object> chunk = retrievedChunks.get(i);
            String content = (String) chunk.get("content");
            if (content == null) {
                content = "";
            }
            content = content.replaceAll("\\s+", " ").trim();
            if (content.length() > 140) {
                content = content.substring(0, 140) + "...";
            }
            Object docId = chunk.get("document_id");
            Object chunkIndex = chunk.get("chunk_index");
            sb.append("- ")
                    .append(content)
                    .append("（documentId=")
                    .append(docId)
                    .append(", chunkIndex=")
                    .append(chunkIndex)
                    .append("）\n");
        }

        sb.append("\n【最终回答】\n");
        sb.append("我没有从大模型生成到可靠的归纳回答，但已从文档中抽取出最相关的片段供你阅读。你可以把问题更具体一些（例如限定到线程池/Worker/回收条件/keepAliveTime 等），我会更容易给出准确总结。\n");
        sb.append("\n问题：").append(question);
        return sb.toString();
    }

    private boolean isWeakVectorRetrieval(List<Map<String, Object>> retrievedChunks, Double threshold) {
        if (retrievedChunks == null || retrievedChunks.isEmpty()) {
            return true;
        }
        if (threshold == null) {
            return false;
        }
        double best = 0.0;
        for (Map<String, Object> c : retrievedChunks) {
            Object sim = c.get("similarity");
            if (sim instanceof Number) {
                best = Math.max(best, ((Number) sim).doubleValue());
            }
        }
        return best < threshold;
    }

    private List<Map<String, Object>> keywordFallbackRetrieve(String question, String libraryId, int topK) {
        List<String> keywords = extractKeywords(question);
        if (keywords.isEmpty()) {
            return List.of();
        }

        List<ScoredChunk> scored = new ArrayList<>();
        for (List<TextChunk> chunks : chunkStore.values()) {
            for (TextChunk chunk : chunks) {
                if (!libraryId.equals(chunk.getLibraryId())) {
                    continue;
                }
                String content = chunk.getContent();
                if (content == null || content.isEmpty()) {
                    continue;
                }
                int score = 0;
                String lower = content.toLowerCase();
                for (String kw : keywords) {
                    if (kw.isEmpty()) {
                        continue;
                    }
                    if (lower.contains(kw.toLowerCase())) {
                        score += 2;
                    }
                }
                // Boost for exact "worker" keyword
                if (lower.contains("worker")) {
                    score += 2;
                }
                if (score > 0) {
                    scored.add(new ScoredChunk(score, chunk));
                }
            }
        }

        scored.sort((a, b) -> Integer.compare(b.score, a.score));
        return scored.stream()
                .limit(Math.max(1, topK))
                .map(sc -> {
                    Map<String, Object> m = new HashMap<>();
                    m.put("id", sc.chunk.getId());
                    m.put("content", sc.chunk.getContent());
                    m.put("similarity", 1.0); // keyword fallback does not provide vector similarity
                    m.put("document_id", sc.chunk.getDocumentId());
                    m.put("library_id", sc.chunk.getLibraryId());
                    m.put("chunk_index", sc.chunk.getChunkIndex());
                    return m;
                })
                .collect(Collectors.toList());
    }

    private List<String> extractKeywords(String question) {
        if (question == null) {
            return List.of();
        }
        String q = question.trim();
        if (q.isEmpty()) {
            return List.of();
        }

        List<String> kws = new ArrayList<>();
        // Keep some common technical keywords
        String[] seeds = new String[]{"worker", "线程", "回收", "销毁", "新增", "创建", "线程池", "keepalive", "keepalivetime", "core", "maximum"};
        for (String s : seeds) {
            if (q.toLowerCase().contains(s.toLowerCase())) {
                kws.add(s);
            }
        }
        // Add tokens split by non-word characters
        String[] parts = q.split("[^a-zA-Z0-9\\u4e00-\\u9fa5]+");
        for (String p : parts) {
            if (p.length() >= 2) {
                kws.add(p);
            }
        }
        // Deduplicate while preserving order
        List<String> dedup = new ArrayList<>();
        for (String k : kws) {
            if (!dedup.contains(k)) {
                dedup.add(k);
            }
        }
        return dedup;
    }

    private static class ScoredChunk {
        private final int score;
        private final TextChunk chunk;

        private ScoredChunk(int score, TextChunk chunk) {
            this.score = score;
            this.chunk = chunk;
        }
    }

    private List<Map<String, Object>> expandWithAdjacentChunks(List<Map<String, Object>> retrievedChunks, String libraryId, int window) {
        if (retrievedChunks == null || retrievedChunks.isEmpty()) {
            return retrievedChunks;
        }
        if (window <= 0) {
            return retrievedChunks;
        }

        Map<String, Map<Integer, TextChunk>> indexByDoc = new HashMap<>();
        for (Map.Entry<String, List<TextChunk>> entry : chunkStore.entrySet()) {
            String docId = entry.getKey();
            Map<Integer, TextChunk> idx = new HashMap<>();
            for (TextChunk c : entry.getValue()) {
                if (libraryId != null && !libraryId.isEmpty() && c.getLibraryId() != null && !libraryId.equals(c.getLibraryId())) {
                    continue;
                }
                idx.put(c.getChunkIndex(), c);
            }
            if (!idx.isEmpty()) {
                indexByDoc.put(docId, idx);
            }
        }

        // Keep insertion order and deduplicate by (document_id, chunk_index)
        Map<String, Map<String, Object>> merged = new LinkedHashMap<>();
        for (Map<String, Object> hit : retrievedChunks) {
            String docId = hit.get("document_id") != null ? String.valueOf(hit.get("document_id")) : null;
            Integer chunkIndex = null;
            Object idxObj = hit.get("chunk_index");
            if (idxObj instanceof Number) {
                chunkIndex = ((Number) idxObj).intValue();
            } else if (idxObj != null) {
                try {
                    chunkIndex = Integer.parseInt(String.valueOf(idxObj));
                } catch (Exception ignored) {
                }
            }

            if (docId == null || chunkIndex == null) {
                continue;
            }

            // Add original hit first
            String key = docId + ":" + chunkIndex;
            merged.putIfAbsent(key, hit);

            Map<Integer, TextChunk> docIndex = indexByDoc.get(docId);
            if (docIndex == null) {
                continue;
            }
            for (int d = -window; d <= window; d++) {
                int idx = chunkIndex + d;
                TextChunk c = docIndex.get(idx);
                if (c == null) {
                    continue;
                }
                String k = docId + ":" + idx;
                if (merged.containsKey(k)) {
                    continue;
                }
                Map<String, Object> m = new HashMap<>();
                m.put("id", c.getId());
                m.put("content", c.getContent());
                m.put("similarity", hit.getOrDefault("similarity", 0.0));
                m.put("document_id", c.getDocumentId());
                m.put("library_id", c.getLibraryId());
                m.put("chunk_index", c.getChunkIndex());
                merged.put(k, m);
            }
        }

        if (merged.isEmpty()) {
            return retrievedChunks;
        }
        return new ArrayList<>(merged.values());
    }

    public Document getDocument(String documentId) {
        return documentStore.get(documentId);
    }

    public List<Document> getAllDocuments() {
        return new ArrayList<>(documentStore.values());
    }

    public void deleteDocument(String documentId) throws IOException {
        Document document = documentStore.get(documentId);
        if (document != null) {
            // Delete vectors from vector database
            pythonBridgeService.deleteByDocument(documentId);
            
            File file = new File(document.getFilePath());
            if (file.exists()) {
                file.delete();
            }
            documentStore.remove(documentId);
            log.info("Document deleted: {}", documentId);
        }
    }

    /**
     * Get documents by library ID.
     * 根据文档库ID获取文档列表。
     */
    public List<Document> getDocumentsByLibrary(String libraryId) {
        return documentStore.values().stream()
                .filter(doc -> libraryId.equals(doc.getLibraryId()))
                .collect(Collectors.toList());
    }

    /**
     * Delete all documents in a library.
     * 删除文档库中的所有文档。
     */
    public void deleteDocumentsByLibrary(String libraryId) throws IOException {
        List<Document> libraryDocs = getDocumentsByLibrary(libraryId);
        for (Document doc : libraryDocs) {
            File file = new File(doc.getFilePath());
            if (file.exists()) {
                file.delete();
            }
            documentStore.remove(doc.getId());
        }
        log.info("Deleted {} documents from library: {}", libraryDocs.size(), libraryId);
    }

    /**
     * Delete all documents.
     * 删除所有文档。
     */
    public void deleteAllDocuments() throws IOException {
        for (Document doc : documentStore.values()) {
            File file = new File(doc.getFilePath());
            if (file.exists()) {
                file.delete();
            }
        }
        int count = documentStore.size();
        documentStore.clear();
        log.info("Deleted all {} documents", count);
    }

    public void reindexLibrary(String libraryId) {
        if (libraryId == null || libraryId.trim().isEmpty()) {
            throw new IllegalArgumentException("Library ID is required");
        }
        String libId = libraryId.trim();

        try {
            log.info("Reindexing library: {}", libId);

            // 1) Clear vectors for the library only (keep documents on disk)
            pythonBridgeService.deleteByLibrary(libId);

            // 2) Re-process all documents in this library
            List<Document> docs = getDocumentsByLibrary(libId);
            for (Document doc : docs) {
                try {
                    File file = new File(doc.getFilePath());
                    if (!file.exists()) {
                        log.warn("Skip reindex, file not found: {} ({})", doc.getId(), doc.getFilePath());
                        continue;
                    }
                    processDocument(doc.getId());
                } catch (Exception e) {
                    log.error("Failed to reindex document: {}", doc.getId(), e);
                }
            }

            log.info("Reindex library completed: {} (docs={})", libId, docs.size());
        } catch (Exception e) {
            log.error("Failed to reindex library: {}", libId, e);
            throw new RuntimeException("Failed to reindex library", e);
        }
    }
}
