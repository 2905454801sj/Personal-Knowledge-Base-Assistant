package com.ai.knowledge.service;

import com.ai.knowledge.config.AppConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import okhttp3.*;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class LlmService {

    private final AppConfig appConfig;
    private final OkHttpClient httpClient = new OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(300, TimeUnit.SECONDS)  // 5 minutes for LLM generation
            .writeTimeout(30, TimeUnit.SECONDS)
            .build();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    /**
     * Generate answer using the selected LLM provider.
     * 使用选定的大模型提供商生成回答。
     *
     * @param question User question / 用户问题
     * @param retrievedChunks Relevant document chunks / 相关文档切片
     * @param provider LLM provider to use (ollama/gemini/openai/deepseek), null for default / 使用的LLM提供商，null则使用默认
     * @param temperature Temperature parameter (0.0-2.0), null for default / 温度参数，null则使用默认值
     * @return Generated answer / 生成的回答
     */
    public String generateAnswer(String question, List<Map<String, Object>> retrievedChunks, String provider, Double temperature) throws IOException {
        String context = buildContext(retrievedChunks);
        String prompt = buildPrompt(question, context);
        
        // Use default temperature if not specified
        double temp = (temperature != null) ? temperature : 0.2;
        
        // Determine which provider to use
        String selectedProvider = (provider != null && !provider.isEmpty()) 
                ? provider.toLowerCase() 
                : appConfig.getLlm().getDefaultProvider();
        
        log.info("Using LLM provider: {}, temperature: {}", selectedProvider, temp);
        
        switch (selectedProvider) {
            case "ollama":
                if (!appConfig.getLlm().getOllama().isEnabled()) {
                    throw new IOException("Ollama is not enabled. Please enable it in configuration.");
                }
                return generateWithOllama(prompt, temp);
                
            case "gemini":
                if (!appConfig.getLlm().getGemini().isEnabled()) {
                    throw new IOException("Gemini is not enabled. Please enable it in configuration.");
                }
                return generateWithGemini(prompt, temp);
                
            case "openai":
                if (!appConfig.getLlm().getOpenai().isEnabled()) {
                    throw new IOException("OpenAI compatible API is not enabled. Please enable it in configuration.");
                }
                return generateWithOpenAiCompatible(prompt, temp);
                
            case "deepseek":
                if (!appConfig.getLlm().getDeepseek().isEnabled()) {
                    throw new IOException("DeepSeek is not enabled. Please enable it in configuration.");
                }
                return generateWithDeepSeek(prompt, temp);
                
            default:
                throw new IOException("Unknown LLM provider: " + selectedProvider + ". Supported: ollama, gemini, openai, deepseek");
        }
    }
    
    /**
     * Generate answer using the selected LLM provider (backward compatible, uses default temperature).
     */
    public String generateAnswer(String question, List<Map<String, Object>> retrievedChunks, String provider) throws IOException {
        return generateAnswer(question, retrievedChunks, provider, null);
    }
    
    /**
     * Generate answer using default provider (backward compatible).
     * 使用默认提供商生成回答（向后兼容）。
     */
    public String generateAnswer(String question, List<Map<String, Object>> retrievedChunks, boolean useOllama) throws IOException {
        String provider = useOllama ? "ollama" : null;
        return generateAnswer(question, retrievedChunks, provider);
    }

    /**
     * Call Google Gemini API.
     * 调用 Google Gemini API。
     */
    private String generateWithGemini(String prompt, double temperature) throws IOException {
        Map<String, Object> requestBody = new HashMap<>();
        Map<String, Object> content = new HashMap<>();
        Map<String, String> part = new HashMap<>();
        part.put("text", prompt);
        content.put("parts", List.of(part));
        requestBody.put("contents", List.of(content));
        
        // Generation config with temperature
        Map<String, Object> generationConfig = new HashMap<>();
        generationConfig.put("temperature", temperature);
        requestBody.put("generationConfig", generationConfig);
        
        String json = objectMapper.writeValueAsString(requestBody);
        RequestBody body = RequestBody.create(json, JSON);
        
        String url = appConfig.getLlm().getGemini().getApiUrl() + "?key=" + appConfig.getLlm().getGemini().getApiKey();
        
        Request request = new Request.Builder()
                .url(url)
                .post(body)
                .build();
        
        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("Gemini API call failed: " + response);
            }
            
            String responseBody = response.body().string();
            JsonNode jsonNode = objectMapper.readTree(responseBody);
            
            return jsonNode.get("candidates").get(0)
                    .get("content").get("parts").get(0)
                    .get("text").asText();
        }
    }

    /**
     * Call Ollama Local API.
     * 调用 Ollama 本地 API。
     */
    private String generateWithOllama(String prompt, double temperature) throws IOException {
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("model", appConfig.getLlm().getOllama().getModel());
        requestBody.put("prompt", prompt);
        requestBody.put("stream", false);
        
        // Set generation options
        Map<String, Object> options = new HashMap<>();
        options.put("temperature", temperature);
        options.put("top_p", 0.9);
        options.put("num_ctx", 4096);     // Context window size
        requestBody.put("options", options);
        
        String json = objectMapper.writeValueAsString(requestBody);
        RequestBody body = RequestBody.create(json, JSON);
        
        Request request = new Request.Builder()
                .url(appConfig.getLlm().getOllama().getApiUrl())
                .post(body)
                .build();
        
        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("Ollama API call failed: " + response);
            }
            
            String responseBody = response.body().string();
            JsonNode jsonNode = objectMapper.readTree(responseBody);
            
            return jsonNode.get("response").asText();
        }
    }

    /**
     * Call OpenAI compatible API (supports OpenAI, DeepSeek, Moonshot, etc.).
     * 调用 OpenAI 兼容 API（支持 OpenAI、DeepSeek、Moonshot 等）。
     */
    private String generateWithOpenAiCompatible(String prompt, double temperature) throws IOException {
        AppConfig.Llm.OpenAiCompatible config = appConfig.getLlm().getOpenai();
        
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("model", config.getModel());
        requestBody.put("temperature", temperature);
        requestBody.put("top_p", 0.9);
        requestBody.put("max_tokens", 4096);
        
        // Build messages array (chat format)
        Map<String, String> systemMessage = new HashMap<>();
        systemMessage.put("role", "system");
        systemMessage.put("content", "你是一个专业的文档问答助手。必须严格基于用户提供的上下文回答，禁止编造。回答要尽量详细、结构化，并优先给出问题的精确细节，再给总览。");
        
        Map<String, String> userMessage = new HashMap<>();
        userMessage.put("role", "user");
        userMessage.put("content", prompt);
        
        requestBody.put("messages", List.of(systemMessage, userMessage));
        
        String json = objectMapper.writeValueAsString(requestBody);
        RequestBody body = RequestBody.create(json, JSON);
        
        Request request = new Request.Builder()
                .url(config.getApiUrl())
                .addHeader("Authorization", "Bearer " + config.getApiKey())
                .addHeader("Content-Type", "application/json")
                .post(body)
                .build();
        
        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                String errorBody = response.body() != null ? response.body().string() : "No error body";
                throw new IOException("OpenAI compatible API call failed: " + response.code() + " - " + errorBody);
            }
            
            String responseBody = response.body().string();
            JsonNode jsonNode = objectMapper.readTree(responseBody);
            
            return jsonNode.get("choices").get(0)
                    .get("message").get("content").asText();
        }
    }

    /**
     * Call DeepSeek API.
     * 调用 DeepSeek API。
     */
    private String generateWithDeepSeek(String prompt, double temperature) throws IOException {
        AppConfig.Llm.DeepSeek config = appConfig.getLlm().getDeepseek();
        
        Map<String, Object> requestBody = new HashMap<>();
        requestBody.put("model", config.getModel());
        requestBody.put("temperature", temperature);
        requestBody.put("top_p", 0.9);
        requestBody.put("max_tokens", 4096);
        
        // Build messages array (chat format)
        Map<String, String> systemMessage = new HashMap<>();
        systemMessage.put("role", "system");
        systemMessage.put("content", "你是一个专业的文档问答助手。必须严格基于用户提供的上下文回答，禁止编造。回答要尽量详细、结构化，并优先给出问题的精确细节，再给总览。");
        
        Map<String, String> userMessage = new HashMap<>();
        userMessage.put("role", "user");
        userMessage.put("content", prompt);
        
        requestBody.put("messages", List.of(systemMessage, userMessage));
        
        String json = objectMapper.writeValueAsString(requestBody);
        RequestBody body = RequestBody.create(json, JSON);
        
        Request request = new Request.Builder()
                .url(config.getApiUrl())
                .addHeader("Authorization", "Bearer " + config.getApiKey())
                .addHeader("Content-Type", "application/json")
                .post(body)
                .build();
        
        try (Response response = httpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                String errorBody = response.body() != null ? response.body().string() : "No error body";
                throw new IOException("DeepSeek API call failed: " + response.code() + " - " + errorBody);
            }
            
            String responseBody = response.body().string();
            JsonNode jsonNode = objectMapper.readTree(responseBody);
            
            return jsonNode.get("choices").get(0)
                    .get("message").get("content").asText();
        }
    }

    /**
     * Build context string from retrieved chunks.
     * 从检索到的切片构建上下文内容。
     */
    private String buildContext(List<Map<String, Object>> retrievedChunks) {
        StringBuilder context = new StringBuilder();
        for (int i = 0; i < retrievedChunks.size(); i++) {
            Map<String, Object> chunk = retrievedChunks.get(i);
            context.append("片段 ").append(i + 1).append(": ");
            context.append("documentId=").append(chunk.get("document_id"));
            context.append(", chunkIndex=").append(chunk.get("chunk_index"));
            context.append(", similarity=").append(chunk.get("similarity"));
            context.append("\n");
            context.append(chunk.get("content")).append("\n\n");
        }
        return context.toString();
    }

    /**
     * Construct the final prompt with system instructions, context and question.
     * 构建最终提示词，包含系统指令、上下文和用户问题。
     */
    private String buildPrompt(String question, String context) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("你是一个专业的文档问答助手。你必须严格基于【上下文】中的内容回答，禁止编造。\n\n");
        prompt.append("规则：\n");
        prompt.append("1）只能使用上下文中的信息作答；不得引入上下文之外的知识或猜测。\n");
        prompt.append("2）必须优先回答问题的\"细节\"，给出清晰定义、流程、条件、状态列表、关键字段/方法/公式/表格等。\n");
        prompt.append("3）每一条关键结论都要在句末标注引用：例如（片段2）或（片段2、片段5）。引用必须来自上下文中的片段编号。\n");
        prompt.append("4）最后再给【总览】：用 5-12 条要点总结相关章节/主题脉络，帮助用户快速理解全局。\n");
        prompt.append("5）如果上下文确实不足以回答，请直接回复：\"未在已上传的文档中找到相关信息。\"\n");
        prompt.append("6）回答使用与问题相同的语言（本次为中文），且回答不应只用几句话，尽量详尽。\n\n");
        prompt.append("=== 上下文开始 ===\n");
        prompt.append(context);
        prompt.append("=== 上下文结束 ===\n\n");
        prompt.append("问题：").append(question).append("\n\n");
        prompt.append("请按以下格式输出：\n");
        prompt.append("【细节回答】\n...\n\n【总览】\n- ...\n");
        return prompt.toString();
    }
}
