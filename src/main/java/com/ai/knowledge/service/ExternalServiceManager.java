package com.ai.knowledge.service;

import com.ai.knowledge.config.AppConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import jakarta.annotation.PreDestroy;
import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Service to manage external services (Python embedding service and Ollama).
 * 管理外部服务（Python embedding 服务和 Ollama）的服务类。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ExternalServiceManager {

    private final AppConfig appConfig;
    
    @Value("${app.external.python.script-path:python/embedding_service.py}")
    private String pythonScriptPath;
    
    @Value("${app.external.python.auto-start:true}")
    private boolean pythonAutoStart;
    
    @Value("${app.external.ollama.auto-start:true}")
    private boolean ollamaAutoStart;
    
    @Value("${app.external.startup.max-wait-seconds:60}")
    private int maxWaitSeconds;
    
    @Value("${app.external.startup.check-interval-ms:2000}")
    private int checkIntervalMs;
    
    private final OkHttpClient httpClient = new OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build();
    
    private Process pythonProcess;

    /**
     * Called when application is ready, check and start external services.
     * 应用启动完成后调用，检查并启动外部服务。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        log.info("========================================");
        log.info("Checking external services...");
        log.info("========================================");
        
        // Check and start Python embedding service
        if (pythonAutoStart) {
            checkAndStartPythonService();
        } else {
            log.info("Python auto-start is disabled");
        }
        
        // Check and start Ollama service
        if (ollamaAutoStart && appConfig.getLlm().getOllama().isEnabled()) {
            checkAndStartOllamaService();
        } else {
            log.info("Ollama auto-start is disabled or Ollama is not enabled");
        }
        
        log.info("========================================");
        log.info("External services check completed");
        log.info("========================================");
    }

    /**
     * Check if Python embedding service is running, start if not.
     * 检查 Python embedding 服务是否运行，如果没有则启动。
     */
    private void checkAndStartPythonService() {
        String healthUrl = appConfig.getPython().getEmbeddingServiceUrl() + "/health";
        
        if (isServiceHealthy(healthUrl)) {
            log.info("✓ Python embedding service is already running at {}", 
                    appConfig.getPython().getEmbeddingServiceUrl());
            return;
        }
        
        log.info("Python embedding service not running, attempting to start...");
        
        try {
            startPythonService();
            
            // Wait for service to be ready
            if (waitForService(healthUrl, "Python embedding service")) {
                log.info("✓ Python embedding service started successfully");
            } else {
                log.error("✗ Python embedding service failed to start within {} seconds", maxWaitSeconds);
            }
        } catch (Exception e) {
            log.error("✗ Failed to start Python embedding service: {}", e.getMessage());
        }
    }

    /**
     * Check if Ollama service is running, start if not.
     * 检查 Ollama 服务是否运行，如果没有则启动。
     */
    private void checkAndStartOllamaService() {
        String ollamaUrl = appConfig.getLlm().getOllama().getApiUrl();
        // Extract base URL (remove /api/generate)
        String baseUrl = ollamaUrl.replace("/api/generate", "");
        String healthUrl = baseUrl + "/api/tags";
        
        if (isServiceHealthy(healthUrl)) {
            log.info("✓ Ollama service is already running at {}", baseUrl);
            return;
        }
        
        log.info("Ollama service not running, attempting to start...");
        
        try {
            startOllamaService();
            
            // Wait for service to be ready
            if (waitForService(healthUrl, "Ollama service")) {
                log.info("✓ Ollama service started successfully");
            } else {
                log.error("✗ Ollama service failed to start within {} seconds", maxWaitSeconds);
                log.error("  Please start Ollama manually: ollama serve");
            }
        } catch (Exception e) {
            log.error("✗ Failed to start Ollama service: {}", e.getMessage());
            log.error("  Please start Ollama manually: ollama serve");
        }
    }

    /**
     * Start Python embedding service.
     * 启动 Python embedding 服务。
     */
    private void startPythonService() throws Exception {
        // Get project root directory
        String projectRoot = System.getProperty("user.dir");
        File scriptFile = new File(projectRoot, pythonScriptPath);
        
        if (!scriptFile.exists()) {
            throw new RuntimeException("Python script not found: " + scriptFile.getAbsolutePath());
        }
        
        log.info("Starting Python service from: {}", scriptFile.getAbsolutePath());
        
        ProcessBuilder pb;
        String os = System.getProperty("os.name").toLowerCase();
        
        if (os.contains("win")) {
            // Windows
            pb = new ProcessBuilder("python", scriptFile.getAbsolutePath());
        } else {
            // Linux/Mac
            pb = new ProcessBuilder("python3", scriptFile.getAbsolutePath());
        }
        
        pb.directory(scriptFile.getParentFile());
        pb.redirectErrorStream(true);

        pb.environment().put("PYTHONIOENCODING", "utf-8");
        pb.environment().put("PYTHONUTF8", "1");
        pb.environment().put("ANONYMIZED_TELEMETRY", "False");
        
        // Pass embedding configuration to Python service
        // 传递 embedding 配置给 Python 服务
        AppConfig.Python.Embedding embeddingConfig = appConfig.getPython().getEmbedding();
        pb.environment().put("EMBEDDING_MODE", embeddingConfig.getMode());
        pb.environment().put("EMBEDDING_API_PROVIDER", embeddingConfig.getApiProvider());
        pb.environment().put("EMBEDDING_API_URL", embeddingConfig.getApiUrl());
        pb.environment().put("EMBEDDING_API_KEY", embeddingConfig.getApiKey());
        pb.environment().put("EMBEDDING_API_MODEL", embeddingConfig.getApiModel());
        pb.environment().put("EMBEDDING_MODEL_NAME", embeddingConfig.getLocalModel());
        
        pythonProcess = pb.start();
        
        // Start a thread to read and log Python output
        new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(pythonProcess.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    log.debug("[Python] {}", line);
                }
            } catch (Exception e) {
                // Process ended
            }
        }, "python-output-reader").start();
        
        log.info("Python process started with PID: {}", pythonProcess.pid());
    }

    /**
     * Start Ollama service.
     * 启动 Ollama 服务。
     */
    private void startOllamaService() throws Exception {
        String os = System.getProperty("os.name").toLowerCase();
        ProcessBuilder pb;
        
        if (os.contains("win")) {
            // Windows - try to start Ollama
            pb = new ProcessBuilder("cmd", "/c", "start", "/b", "ollama", "serve");
        } else {
            // Linux/Mac
            pb = new ProcessBuilder("ollama", "serve");
        }
        
        pb.redirectErrorStream(true);
        Process process = pb.start();
        
        // Don't keep reference to Ollama process as it runs independently
        log.info("Ollama serve command executed");
    }

    /**
     * Check if a service is healthy by calling its health endpoint.
     * 通过调用健康检查端点检查服务是否健康。
     */
    private boolean isServiceHealthy(String healthUrl) {
        try {
            Request request = new Request.Builder()
                    .url(healthUrl)
                    .get()
                    .build();
            
            try (Response response = httpClient.newCall(request).execute()) {
                return response.isSuccessful();
            }
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Wait for a service to become healthy.
     * 等待服务变为健康状态。
     */
    private boolean waitForService(String healthUrl, String serviceName) {
        int waited = 0;
        while (waited < maxWaitSeconds * 1000) {
            if (isServiceHealthy(healthUrl)) {
                return true;
            }
            
            try {
                Thread.sleep(checkIntervalMs);
                waited += checkIntervalMs;
                log.info("Waiting for {} to start... ({}/{}s)", 
                        serviceName, waited / 1000, maxWaitSeconds);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    /**
     * Cleanup when application shuts down.
     * 应用关闭时清理资源。
     */
    @PreDestroy
    public void onShutdown() {
        log.info("Shutting down external services...");
        
        if (pythonProcess != null && pythonProcess.isAlive()) {
            log.info("Stopping Python embedding service...");
            pythonProcess.destroy();
            try {
                if (!pythonProcess.waitFor(5, TimeUnit.SECONDS)) {
                    pythonProcess.destroyForcibly();
                }
                log.info("Python embedding service stopped");
            } catch (InterruptedException e) {
                pythonProcess.destroyForcibly();
            }
        }
    }

    /**
     * Get Python service status.
     * 获取 Python 服务状态。
     */
    public boolean isPythonServiceRunning() {
        String healthUrl = appConfig.getPython().getEmbeddingServiceUrl() + "/health";
        return isServiceHealthy(healthUrl);
    }

    /**
     * Get Ollama service status.
     * 获取 Ollama 服务状态。
     */
    public boolean isOllamaServiceRunning() {
        String ollamaUrl = appConfig.getLlm().getOllama().getApiUrl();
        String baseUrl = ollamaUrl.replace("/api/generate", "");
        String healthUrl = baseUrl + "/api/tags";
        return isServiceHealthy(healthUrl);
    }
}
