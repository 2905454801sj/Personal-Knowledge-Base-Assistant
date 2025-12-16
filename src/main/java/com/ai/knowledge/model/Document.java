package com.ai.knowledge.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Document {
    private String id;
    private String libraryId;  // 所属文档库ID
    private String filename;
    private String originalFilename;
    private long fileSize;
    private String filePath;
    private DocumentStatus status;
    private LocalDateTime uploadTime;
    private LocalDateTime processedTime;
    private int totalChunks;
    private String errorMessage;
    private List<String> chunkIds;

    public enum DocumentStatus {
        UPLOADED,
        PROCESSING,
        COMPLETED,
        FAILED
    }
}
