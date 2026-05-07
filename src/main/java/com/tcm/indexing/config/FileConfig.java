package com.tcm.indexing.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import java.util.List;

@Data
@Configuration
@ConfigurationProperties(prefix = "file")
public class FileConfig {
    private String uploadDir;
    private String outputDir;
    private List<String> bookRoots;
}

