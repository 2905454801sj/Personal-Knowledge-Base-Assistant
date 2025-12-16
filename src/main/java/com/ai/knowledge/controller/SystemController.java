package com.ai.knowledge.controller;

import com.ai.knowledge.config.AppConfig;
import com.ai.knowledge.service.ExternalServiceManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/**
 * System status and management controller.
 * 系统状态和管理控制器。
 */
@Slf4j
@RestController
@RequestMapping("/api/system")
@RequiredArgsConstructor
public class SystemController {

    private final ExternalServiceManager externalServiceManager;
    private final AppConfig appConfig;

    /**
     * Get system status including external services.
     * 获取系统状态，包括外部服务状态。
     */
    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getSystemStatus() {
        Map<String, Object> status = new HashMap<>();
        
        // Python service status
        Map<String, Object> pythonStatus = new HashMap<>();
        pythonStatus.put("running", externalServiceManager.isPythonServiceRunning());
        pythonStatus.put("url", appConfig.getPython().getEmbeddingServiceUrl());
        status.put("pythonEmbeddingService", pythonStatus);
        
        // Ollama service status
        Map<String, Object> ollamaStatus = new HashMap<>();
        ollamaStatus.put("running", externalServiceManager.isOllamaServiceRunning());
        ollamaStatus.put("enabled", appConfig.getLlm().getOllama().isEnabled());
        ollamaStatus.put("model", appConfig.getLlm().getOllama().getModel());
        ollamaStatus.put("url", appConfig.getLlm().getOllama().getApiUrl());
        status.put("ollamaService", ollamaStatus);
        
        // Overall status
        boolean allServicesRunning = externalServiceManager.isPythonServiceRunning() 
                && (!appConfig.getLlm().getOllama().isEnabled() || externalServiceManager.isOllamaServiceRunning());
        status.put("allServicesReady", allServicesRunning);
        
        return ResponseEntity.ok(status);
    }

    /**
     * Health check endpoint.
     * 健康检查接口。
     */
    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> healthCheck() {
        Map<String, Object> health = new HashMap<>();
        health.put("status", "UP");
        health.put("pythonService", externalServiceManager.isPythonServiceRunning() ? "UP" : "DOWN");
        health.put("ollamaService", externalServiceManager.isOllamaServiceRunning() ? "UP" : "DOWN");
        return ResponseEntity.ok(health);
    }
}
