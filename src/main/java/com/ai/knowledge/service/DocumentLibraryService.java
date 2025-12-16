package com.ai.knowledge.service;

import com.ai.knowledge.model.Document;
import com.ai.knowledge.model.DocumentLibrary;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

/**
 * Service for managing document libraries.
 * 文档库管理服务。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentLibraryService {

    private final PythonBridgeService pythonBridgeService;
    
    private final Map<String, DocumentLibrary> libraryStore = new ConcurrentHashMap<>();

    @PostConstruct
    public void initDefaultLibrary() {
        libraryStore.computeIfAbsent("1", id -> DocumentLibrary.builder()
                .id("1")
                .name("默认文档库")
                .description("默认文档库")
                .createTime(LocalDateTime.now())
                .updateTime(LocalDateTime.now())
                .documentCount(0)
                .build());
    }

    public DocumentLibrary getOrCreateLibrary(String libraryId) {
        if (libraryId == null || libraryId.trim().isEmpty()) {
            throw new IllegalArgumentException("Library ID is required");
        }

        String id = libraryId.trim();
        return libraryStore.computeIfAbsent(id, key -> DocumentLibrary.builder()
                .id(key)
                .name("文档库-" + key)
                .description("自动创建")
                .createTime(LocalDateTime.now())
                .updateTime(LocalDateTime.now())
                .documentCount(0)
                .build());
    }

    /**
     * Create a new document library.
     * 创建新的文档库。
     */
    public DocumentLibrary createLibrary(String name, String description) {
        String libraryId = UUID.randomUUID().toString();
        
        DocumentLibrary library = DocumentLibrary.builder()
                .id(libraryId)
                .name(name)
                .description(description)
                .createTime(LocalDateTime.now())
                .updateTime(LocalDateTime.now())
                .documentCount(0)
                .build();
        
        libraryStore.put(libraryId, library);
        log.info("Created document library: {} ({})", name, libraryId);
        
        return library;
    }

    /**
     * Get a document library by ID.
     * 根据ID获取文档库。
     */
    public DocumentLibrary getLibrary(String libraryId) {
        return libraryStore.get(libraryId);
    }

    /**
     * Get all document libraries.
     * 获取所有文档库。
     */
    public List<DocumentLibrary> getAllLibraries() {
        return new ArrayList<>(libraryStore.values());
    }

    /**
     * Update a document library.
     * 更新文档库信息。
     */
    public DocumentLibrary updateLibrary(String libraryId, String name, String description) {
        DocumentLibrary library = libraryStore.get(libraryId);
        if (library == null) {
            throw new IllegalArgumentException("Library not found: " + libraryId);
        }
        
        if (name != null && !name.isEmpty()) {
            library.setName(name);
        }
        if (description != null) {
            library.setDescription(description);
        }
        library.setUpdateTime(LocalDateTime.now());
        
        log.info("Updated document library: {}", libraryId);
        return library;
    }

    /**
     * Delete a document library (metadata only, documents handled separately).
     * 删除文档库（仅元数据，文档由其他服务处理）。
     */
    public void deleteLibrary(String libraryId) {
        DocumentLibrary library = libraryStore.remove(libraryId);
        if (library != null) {
            log.info("Deleted document library: {} ({})", library.getName(), libraryId);
        }
    }

    /**
     * Increment document count for a library.
     * 增加文档库的文档计数。
     */
    public void incrementDocumentCount(String libraryId) {
        DocumentLibrary library = libraryStore.get(libraryId);
        if (library != null) {
            library.setDocumentCount(library.getDocumentCount() + 1);
            library.setUpdateTime(LocalDateTime.now());
        }
    }

    /**
     * Decrement document count for a library.
     * 减少文档库的文档计数。
     */
    public void decrementDocumentCount(String libraryId) {
        DocumentLibrary library = libraryStore.get(libraryId);
        if (library != null && library.getDocumentCount() > 0) {
            library.setDocumentCount(library.getDocumentCount() - 1);
            library.setUpdateTime(LocalDateTime.now());
        }
    }

    /**
     * Clear vector database for a specific library.
     * 清理指定文档库的向量数据库。
     */
    public void clearLibraryVectors(String libraryId) throws IOException {
        log.info("Clearing vectors for library: {}", libraryId);
        pythonBridgeService.deleteByLibrary(libraryId);
        
        DocumentLibrary library = libraryStore.get(libraryId);
        if (library != null) {
            library.setDocumentCount(0);
            library.setUpdateTime(LocalDateTime.now());
        }
        
        log.info("Cleared vectors for library: {}", libraryId);
    }

    /**
     * Clear entire vector database (global reset).
     * 清理整个向量数据库（全局重置）。
     */
    public void clearAllVectors() throws IOException {
        log.info("Clearing all vectors (global reset)");
        pythonBridgeService.deleteAll();
        
        // Reset all library document counts
        for (DocumentLibrary library : libraryStore.values()) {
            library.setDocumentCount(0);
            library.setUpdateTime(LocalDateTime.now());
        }
        
        log.info("Cleared all vectors");
    }

    /**
     * Check if library exists.
     * 检查文档库是否存在。
     */
    public boolean libraryExists(String libraryId) {
        return libraryStore.containsKey(libraryId);
    }
}
