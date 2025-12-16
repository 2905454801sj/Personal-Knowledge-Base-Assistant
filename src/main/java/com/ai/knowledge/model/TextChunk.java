package com.ai.knowledge.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TextChunk {
    private String id;
    private String documentId;
    private String libraryId;  // 所属文档库ID
    private String content;
    private int chunkIndex;
    private int startPosition;
    private int endPosition;
}
