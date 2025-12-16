package com.ai.knowledge.controller;

import com.ai.knowledge.model.DocumentLibrary;
import com.ai.knowledge.service.DocumentLibraryService;
import com.ai.knowledge.service.DocumentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * REST Controller for document library management.
 * 文档库管理 REST 控制器。
 */
@Slf4j
@RestController
@RequestMapping("/api/libraries")
@RequiredArgsConstructor
public class DocumentLibraryController {

    private final DocumentLibraryService libraryService;
    private final DocumentService documentService;

    /**
     * Create a new document library.
     * 创建新的文档库。
     */
    @PostMapping
    public ResponseEntity<?> createLibrary(@RequestBody Map<String, String> request) {
        try {
            String name = request.get("name");
            String description = request.get("description");
            
            if (name == null || name.trim().isEmpty()) {
                return ResponseEntity.badRequest()
                        .body(Map.of("error", "Library name is required"));
            }
            
            DocumentLibrary library = libraryService.createLibrary(name.trim(), description);
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "library", library,
                    "message", "Document library created successfully"
            ));
        } catch (Exception e) {
            log.error("Failed to create library", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * Get all document libraries.
     * 获取所有文档库列表。
     */
    @GetMapping
    public ResponseEntity<List<DocumentLibrary>> getAllLibraries() {
        return ResponseEntity.ok(libraryService.getAllLibraries());
    }

    /**
     * Get a specific document library.
     * 获取指定文档库详情。
     */
    @GetMapping("/{libraryId}")
    public ResponseEntity<?> getLibrary(@PathVariable String libraryId) {
        DocumentLibrary library = libraryService.getLibrary(libraryId);
        if (library == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("error", "Library not found: " + libraryId));
        }
        return ResponseEntity.ok(library);
    }

    /**
     * Update a document library.
     * 更新文档库信息。
     */
    @PutMapping("/{libraryId}")
    public ResponseEntity<?> updateLibrary(
            @PathVariable String libraryId,
            @RequestBody Map<String, String> request) {
        try {
            if (!libraryService.libraryExists(libraryId)) {
                return ResponseEntity.notFound().build();
            }
            
            String name = request.get("name");
            String description = request.get("description");
            
            DocumentLibrary library = libraryService.updateLibrary(libraryId, name, description);
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "library", library,
                    "message", "Document library updated successfully"
            ));
        } catch (Exception e) {
            log.error("Failed to update library", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * Delete a document library and all its documents.
     * 删除文档库及其所有文档。
     */
    @DeleteMapping("/{libraryId}")
    public ResponseEntity<?> deleteLibrary(@PathVariable String libraryId) {
        try {
            if (!libraryService.libraryExists(libraryId)) {
                return ResponseEntity.notFound().build();
            }
            
            // First clear vectors for this library
            libraryService.clearLibraryVectors(libraryId);
            
            // Delete all documents in this library
            documentService.deleteDocumentsByLibrary(libraryId);
            
            // Delete the library itself
            libraryService.deleteLibrary(libraryId);
            
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "message", "Document library and all its documents deleted"
            ));
        } catch (Exception e) {
            log.error("Failed to delete library", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * Get all documents in a library.
     * 获取文档库中的所有文档。
     */
    @GetMapping("/{libraryId}/documents")
    public ResponseEntity<?> getLibraryDocuments(@PathVariable String libraryId) {
        if (!libraryService.libraryExists(libraryId)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(documentService.getDocumentsByLibrary(libraryId));
    }

    /**
     * Clear vectors for a specific library (format library).
     * 清理指定文档库的向量数据（格式化文档库）。
     */
    @PostMapping("/{libraryId}/clear")
    public ResponseEntity<?> clearLibrary(@PathVariable String libraryId) {
        try {
            if (!libraryService.libraryExists(libraryId)) {
                return ResponseEntity.notFound().build();
            }
            
            // Clear vectors
            libraryService.clearLibraryVectors(libraryId);
            
            // Delete documents
            documentService.deleteDocumentsByLibrary(libraryId);
            
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "message", "Library vectors and documents cleared"
            ));
        } catch (Exception e) {
            log.error("Failed to clear library", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/{libraryId}/reindex")
    public ResponseEntity<?> reindexLibrary(@PathVariable String libraryId) {
        try {
            if (!libraryService.libraryExists(libraryId)) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("error", "Library not found: " + libraryId));
            }

            new Thread(() -> documentService.reindexLibrary(libraryId), "library-reindex-" + libraryId).start();
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "message", "Library reindex started"
            ));
        } catch (Exception e) {
            log.error("Failed to reindex library", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * Clear all vectors globally (format entire vector database).
     * 清理所有向量数据（格式化整个向量数据库）。
     */
    @PostMapping("/clear-all")
    public ResponseEntity<?> clearAllVectors() {
        try {
            libraryService.clearAllVectors();
            documentService.deleteAllDocuments();
            
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "message", "All vectors and documents cleared"
            ));
        } catch (Exception e) {
            log.error("Failed to clear all vectors", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", e.getMessage()));
        }
    }
}
