package com.ai.knowledge.controller;

import com.ai.knowledge.model.Document;
import com.ai.knowledge.model.QueryRequest;
import com.ai.knowledge.model.QueryResponse;
import com.ai.knowledge.service.DocumentLibraryService;
import com.ai.knowledge.service.DocumentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import jakarta.validation.Valid;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/api/documents")
@RequiredArgsConstructor
public class DocumentController {

    private final DocumentService documentService;
    private final DocumentLibraryService libraryService;

    /**
     * Upload a document to a library.
     * 上传文档到文档库。
     *
     * @param file The uploaded file (must be .docx) / 上传的文件（必须是 .docx 格式）
     * @param libraryId The library ID to upload to / 上传到的文档库ID
     * @return Upload result containing document info / 上传结果，包含文档信息
     */
    @PostMapping("/upload")
    public ResponseEntity<Map<String, Object>> uploadDocument(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "libraryId", required = true) String libraryId) {
        try {
            if (file.isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "File is empty"));
            }
            
            if (libraryId == null || libraryId.trim().isEmpty()) {
                return ResponseEntity.badRequest().body(Map.of("error", "Library ID is required"));
            }

            if (!libraryService.libraryExists(libraryId)) {
                libraryService.getOrCreateLibrary(libraryId);
            }
            
            if (!file.getOriginalFilename().endsWith(".docx")) {
                return ResponseEntity.badRequest().body(Map.of("error", "Only .docx files are supported"));
            }
            
            // 1. Save file to disk / 保存文件到磁盘
            Document document = documentService.uploadDocument(file, libraryId);
            
            // 2. Auto-start processing (Async) / 自动开始异步处理（解析+向量化）
            new Thread(() -> documentService.processDocument(document.getId())).start();
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("document", document);
            response.put("message", "Document uploaded and processing started");
            
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            log.error("Failed to upload document", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * Manually trigger document processing.
     * 手动触发文档处理接口（通常上传后会自动触发，此接口用于重试）。
     */
    @PostMapping("/{documentId}/process")
    public ResponseEntity<Map<String, Object>> processDocument(@PathVariable String documentId) {
        try {
            new Thread(() -> documentService.processDocument(documentId)).start();
            
            Map<String, Object> response = new HashMap<>();
            response.put("success", true);
            response.put("message", "Document processing started");
            response.put("documentId", documentId);
            
            return ResponseEntity.ok(response);
            
        } catch (Exception e) {
            log.error("Failed to process document", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * Get document status/details.
     * 获取文档详情/状态。
     */
    @GetMapping("/{documentId}")
    public ResponseEntity<?> getDocument(@PathVariable String documentId) {
        Document document = documentService.getDocument(documentId);
        if (document == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(document);
    }

    /**
     * List all documents.
     * 获取所有文档列表。
     */
    @GetMapping
    public ResponseEntity<List<Document>> getAllDocuments() {
        return ResponseEntity.ok(documentService.getAllDocuments());
    }

    /**
     * Delete a document.
     * 删除文档。
     */
    @DeleteMapping("/{documentId}")
    public ResponseEntity<Map<String, Object>> deleteDocument(@PathVariable String documentId) {
        try {
            documentService.deleteDocument(documentId);
            return ResponseEntity.ok(Map.of("success", true, "message", "Document deleted"));
        } catch (Exception e) {
            log.error("Failed to delete document", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", e.getMessage()));
        }
    }

    /**
     * Query documents (RAG).
     * 智能问答接口 (RAG)。
     */
    @PostMapping("/query")
    public ResponseEntity<?> queryDocuments(@Valid @RequestBody QueryRequest request) {
        try {
            // Validate document status if documentId is provided
            // 如果指定了文档ID，校验文档状态是否就绪
            if (request.getDocumentId() != null) {
                Document doc = documentService.getDocument(request.getDocumentId());
                if (doc == null) {
                    return ResponseEntity.status(HttpStatus.NOT_FOUND)
                            .body(Map.of("error", "Document not found"));
                }
                if (doc.getStatus() != Document.DocumentStatus.COMPLETED) {
                    return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                            .body(Map.of("error", "Document is not ready. Current status: " + doc.getStatus()));
                }
            }

            QueryResponse response = documentService.queryDocuments(request);
            if (request.isIncludeSources()) {
                return ResponseEntity.ok(response);
            }
            return ResponseEntity.ok(Map.of("answer", response.getAnswer()));
        } catch (Exception e) {
            log.error("Failed to query documents", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("error", e.getMessage()));
        }
    }
}
