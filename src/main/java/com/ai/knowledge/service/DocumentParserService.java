package com.ai.knowledge.service;

import lombok.extern.slf4j.Slf4j;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Service;

import java.io.FileInputStream;
import java.io.IOException;
import java.util.List;

@Slf4j
@Service
public class DocumentParserService {

    /**
     * Parse Word (.docx) document and extract text.
     * 解析 Word (.docx) 文档并提取文本。
     *
     * @param filePath Absolute path to the file / 文件绝对路径
     * @return Extracted text content / 提取的文本内容
     */
    public String parseWordDocument(String filePath) throws IOException {
        log.info("Parsing Word document: {}", filePath);
        
        StringBuilder content = new StringBuilder();
        
        try (FileInputStream fis = new FileInputStream(filePath);
             XWPFDocument document = new XWPFDocument(fis)) {
            
            // Extract text from paragraphs
            // 从段落中提取文本
            List<XWPFParagraph> paragraphs = document.getParagraphs();
            for (XWPFParagraph paragraph : paragraphs) {
                String text = paragraph.getText().trim();
                if (!text.isEmpty()) {
                    content.append(text).append("\n");
                }
            }
            
            // Extract text from tables
            // 从表格中提取文本
            List<XWPFTable> tables = document.getTables();
            for (XWPFTable table : tables) {
                for (XWPFTableRow row : table.getRows()) {
                    for (XWPFTableCell cell : row.getTableCells()) {
                        String cellText = cell.getText().trim();
                        if (!cellText.isEmpty()) {
                            content.append(cellText).append(" ");
                        }
                    }
                    content.append("\n");
                }
            }
        }
        
        String result = content.toString().trim();
        log.info("Parsed document, total length: {} characters", result.length());
        return result;
    }
}
