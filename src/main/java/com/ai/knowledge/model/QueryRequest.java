package com.ai.knowledge.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Min;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class QueryRequest {
    @NotBlank(message = "Question cannot be empty")
    private String question;
    
    @Min(value = 1, message = "topK must be at least 1")
    private Integer topK = 8;
    
    private String documentId;
    
    private String libraryId;  // 文档库ID，基于文档库进行查询
    
    private String provider;   // LLM提供商: ollama, gemini, openai, deepseek (null则使用默认配置)

    private Double temperature; // 温度参数 (0.0-2.0)，控制生成随机性，null则使用默认值

    private boolean includeSources = false; // 是否返回引用来源

    @Min(value = 0, message = "maxSources must be >= 0")
    private Integer maxSources = 3; // 最多返回多少条来源

    @Min(value = 0, message = "sourceContentMaxLength must be >= 0")
    private Integer sourceContentMaxLength = 120; // 来源片段最大长度

    private Double minSimilarity; // 最低相似度阈值（可选），避免无根据回答

    private Boolean enableKeywordFallback = true; // 向量检索不佳时，是否启用关键词兜底检索

    private Double keywordFallbackMaxVectorSimilarity = 0.58; // 当最高相似度低于该值时触发关键词兜底

    @Min(value = 0, message = "adjacentChunkWindow must be >= 0")
    private Integer adjacentChunkWindow = 4; // 为每个召回片段补充前后相邻片段数量（chunkIndex±N）
    
    // Backward compatible
    private boolean useOllama = false;
}
