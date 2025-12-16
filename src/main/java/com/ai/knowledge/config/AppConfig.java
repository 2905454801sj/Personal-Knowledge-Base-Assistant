package com.ai.knowledge.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Data
@Configuration
@ConfigurationProperties(prefix = "app")
public class AppConfig {
    private Upload upload = new Upload();
    private Python python = new Python();
    private Llm llm = new Llm();
    private Rag rag = new Rag();

    @Data
    public static class Upload {
        private String directory;
    }

    @Data
    public static class Python {
        private String embeddingServiceUrl;
        private String chromaDbUrl;
        private Embedding embedding = new Embedding();

        @Data
        public static class Embedding {
            private String mode = "local";  // local or api
            private String apiProvider = "jina";  // jina, gemini, openai
            private String apiUrl = "https://generativelanguage.googleapis.com/v1beta/models";
            private String apiKey = "";
            private String apiModel = "gemini-embedding-001";
            private String localModel = "BAAI/bge-m3";
        }
    }

    @Data
    public static class Llm {
        private Gemini gemini = new Gemini();
        private Ollama ollama = new Ollama();
        private OpenAiCompatible openai = new OpenAiCompatible();
        private DeepSeek deepseek = new DeepSeek();
        private String defaultProvider = "ollama";  // ollama, gemini, openai, deepseek

        @Data
        public static class Gemini {
            private String apiKey;
            private String apiUrl;
            private String model;
            private boolean enabled = false;
        }

        @Data
        public static class Ollama {
            private String apiUrl;
            private String model;
            private boolean enabled = true;
        }

        @Data
        public static class OpenAiCompatible {
            private String apiKey;
            private String apiUrl;  // e.g., https://api.openai.com/v1/chat/completions
            private String model;   // e.g., gpt-3.5-turbo, gpt-4
            private boolean enabled = false;
        }

        @Data
        public static class DeepSeek {
            private String apiKey;
            private String apiUrl = "https://api.deepseek.com/v1/chat/completions";
            private String model = "deepseek-chat";
            private boolean enabled = false;
        }
    }

    @Data
    public static class Rag {
        private int chunkSize;
        private int chunkOverlap;
        private int topK;
    }
}
