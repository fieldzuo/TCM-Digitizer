package com.tcm.indexing.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.tcm.indexing.config.ArkConfig;
import lombok.extern.slf4j.Slf4j;
import okhttp3.*;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
public class ArkService {

    private final ArkConfig arkConfig;
    private final ObjectMapper objectMapper;
    private final OkHttpClient client;
    private final Semaphore requestSemaphore;

    public ArkService(ArkConfig arkConfig, ObjectMapper objectMapper) {
        this.arkConfig = arkConfig;
        this.objectMapper = objectMapper;
        this.requestSemaphore = new Semaphore(Math.max(1, arkConfig.getMaxConcurrency()));

        Dispatcher dispatcher = new Dispatcher();
        dispatcher.setMaxRequests(Math.max(1, arkConfig.getMaxRequests()));
        dispatcher.setMaxRequestsPerHost(Math.max(1, arkConfig.getMaxRequestsPerHost()));

        this.client = new OkHttpClient.Builder()
                .dispatcher(dispatcher)
                .connectionPool(new ConnectionPool(
                        Math.max(1, arkConfig.getMaxIdleConnections()),
                        Math.max(1, arkConfig.getKeepAliveMinutes()),
                        TimeUnit.MINUTES
                ))
                .connectTimeout(arkConfig.getConnectTimeout(), TimeUnit.SECONDS)
                .readTimeout(arkConfig.getTimeout(), TimeUnit.SECONDS)
                .writeTimeout(arkConfig.getTimeout(), TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .build();
    }

    public boolean isConfigured() {
        return arkConfig.getApiKey() != null && !arkConfig.getApiKey().isEmpty();
    }

    public String callTextApi(String systemPrompt, String userContent) throws IOException {
        if (!isConfigured()) {
            throw new IllegalStateException("ARK_API_KEY 未配置");
        }
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("model", arkConfig.getModel());
        payload.put("temperature", 0.3);
        payload.put("max_tokens", 4000);
        ArrayNode messages = payload.putArray("messages");
        ObjectNode systemMsg = messages.addObject();
        systemMsg.put("role", "system");
        systemMsg.put("content", systemPrompt);
        ObjectNode userMsg = messages.addObject();
        userMsg.put("role", "user");
        userMsg.put("content", userContent);
        RequestBody body = RequestBody.create(objectMapper.writeValueAsString(payload), MediaType.parse("application/json"));
        Request request = new Request.Builder().url(arkConfig.getEndpoint()).addHeader("Authorization", "Bearer " + arkConfig.getApiKey()).addHeader("Content-Type", "application/json").post(body).build();
        return executeForContent(request);
    }

    public String callImageOcr(String imagePath, String prompt) throws IOException {
        if (!isConfigured()) {
            throw new IllegalStateException("ARK_API_KEY 未配置");
        }
        Path path = Path.of(imagePath);
        byte[] imageBytes = Files.readAllBytes(path);
        String base64Image = Base64.getEncoder().encodeToString(imageBytes);
        String mimeType = Files.probeContentType(path);
        if (mimeType == null) {
            String ext = imagePath.substring(imagePath.lastIndexOf('.') + 1).toLowerCase();
            switch (ext) {
                case "jpg":
                case "jpeg": mimeType = "image/jpeg"; break;
                case "png": mimeType = "image/png"; break;
                case "tif":
                case "tiff": mimeType = "image/tiff"; break;
                default: mimeType = "application/octet-stream";
            }
        }
        String dataUrl = "data:" + mimeType + ";base64," + base64Image;
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("model", arkConfig.getModel());
        payload.put("max_completion_tokens", 65535);
        ArrayNode messages = payload.putArray("messages");
        ObjectNode userMsg = messages.addObject();
        userMsg.put("role", "user");
        ArrayNode content = userMsg.putArray("content");
        ObjectNode imageContent = content.addObject();
        imageContent.put("type", "image_url");
        ObjectNode imageUrl = imageContent.putObject("image_url");
        imageUrl.put("url", dataUrl);
        ObjectNode textContent = content.addObject();
        textContent.put("type", "text");
        textContent.put("text", prompt);
        RequestBody body = RequestBody.create(objectMapper.writeValueAsString(payload), MediaType.parse("application/json"));
        Request request = new Request.Builder().url(arkConfig.getEndpoint()).addHeader("Authorization", "Bearer " + arkConfig.getApiKey()).addHeader("Content-Type", "application/json").post(body).build();
        return executeForContent(request);
    }

    private String executeForContent(Request request) throws IOException {
        acquirePermit();
        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("Ark API错误: " + response.code() + " " + response.body().string());
            }
            JsonNode json = objectMapper.readTree(response.body().string());
            return json.path("choices").path(0).path("message").path("content").asText("").trim();
        } finally {
            requestSemaphore.release();
        }
    }

    private void acquirePermit() throws IOException {
        try {
            requestSemaphore.acquire();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("等待 Ark 请求配额时被中断", e);
        }
    }
}
