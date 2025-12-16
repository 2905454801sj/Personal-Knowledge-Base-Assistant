package com.ai.knowledge.service;

import com.ai.knowledge.config.AppConfig;
import com.ai.knowledge.model.TextChunk;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class TextChunkerService {

    private final AppConfig appConfig;

    /**
     * Split text into overlapping chunks.
     * 将长文本切分为重叠的切片。
     *
     * @param text Original text content / 原始文本内容
     * @param documentId ID of the document / 文档ID
     * @param libraryId ID of the library / 文档库ID
     * @return List of text chunks / 文本切片列表
     */
    public List<TextChunk> chunkText(String text, String documentId, String libraryId) {
        int chunkSize = appConfig.getRag().getChunkSize();
        int overlap = appConfig.getRag().getChunkOverlap();
        
        log.info("Chunking text for document: {}, size: {}, overlap: {}", documentId, chunkSize, overlap);
        
        List<TextChunk> chunks = new ArrayList<>();
        int textLength = text.length();
        int position = 0;
        int chunkIndex = 0;
        
        while (position < textLength) {
            int end = Math.min(position + chunkSize, textLength);
            
            // Try to find a space to break at, to avoid splitting words in the middle
            // 尝试在空格处断开，避免将单词从中间切断
            if (end < textLength) {
                int lastSpace = text.lastIndexOf(' ', end);
                if (lastSpace > position) {
                    end = lastSpace;
                }
            }
            
            String chunkContent = text.substring(position, end).trim();
            
            if (!chunkContent.isEmpty()) {
                TextChunk chunk = TextChunk.builder()
                        .id(UUID.randomUUID().toString())
                        .documentId(documentId)
                        .libraryId(libraryId)
                        .content(chunkContent)
                        .chunkIndex(chunkIndex++)
                        .startPosition(position)
                        .endPosition(end)
                        .build();
                chunks.add(chunk);
            }
            
            // Move position forward, keeping overlap
            // 向前移动位置，保留重叠部分
            int nextPosition = end - overlap;
            
            // Prevent infinite loop or backward movement
            // 防止死循环或向后移动：如果当前切片小于重叠长度，则直接移动到切片末尾
            if (nextPosition <= position) {
                nextPosition = end;
            }
            
            position = nextPosition;
        }
        
        log.info("Created {} chunks for document: {}", chunks.size(), documentId);
        return chunks;
    }
}
