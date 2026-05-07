package com.tcm.indexing.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Data
@Configuration
@ConfigurationProperties(prefix = "ark")
public class ArkConfig {
    private String apiKey;
    private String model = "doubao-seed-1-6-251015";
    private String endpoint = "https://ark.cn-beijing.volces.com/api/v3/chat/completions";
    private int connectTimeout = 10;
    private int timeout = 180;
    private int maxConcurrency = 4;
    private int maxRequests = 8;
    private int maxRequestsPerHost = 4;
    private int maxIdleConnections = 8;
    private int keepAliveMinutes = 5;
}
