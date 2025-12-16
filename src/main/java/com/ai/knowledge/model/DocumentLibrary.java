package com.ai.knowledge.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * Document Library entity - represents a collection of related documents.
 * 文档库实体 - 表示一组相关文档的集合。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DocumentLibrary {
    private String id;
    private String name;
    private String description;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private int documentCount;
}
