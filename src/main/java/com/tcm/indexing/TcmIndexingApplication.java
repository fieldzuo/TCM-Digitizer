package com.tcm.indexing;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.system.ApplicationHome;

import java.nio.file.Files;
import java.nio.file.Path;

@SpringBootApplication
public class TcmIndexingApplication {
    public static void main(String[] args) {
        initializeRuntimePaths();
        SpringApplication.run(TcmIndexingApplication.class, args);
    }

    private static void initializeRuntimePaths() {
        if (System.getProperty("TCM_DATA_ROOT") != null || System.getenv("TCM_DATA_ROOT") != null) {
            return;
        }

        Path appHome = resolveApplicationHome();
        Path dataRoot = appHome.resolve("data").toAbsolutePath().normalize();

        try {
            Files.createDirectories(dataRoot);
            Files.createDirectories(dataRoot.resolve("uploads"));
            Files.createDirectories(dataRoot.resolve("outputs"));
        } catch (Exception e) {
            throw new IllegalStateException("无法初始化数据目录: " + dataRoot, e);
        }

        System.setProperty("TCM_DATA_ROOT", dataRoot.toString().replace('\\', '/'));
    }

    private static Path resolveApplicationHome() {
        Path normalized = new ApplicationHome(TcmIndexingApplication.class)
                .getDir()
                .toPath()
                .toAbsolutePath()
                .normalize();

        if (normalized.getFileName() != null
                && "target".equalsIgnoreCase(normalized.getFileName().toString())
                && normalized.getParent() != null) {
            return normalized.getParent();
        }

        if (normalized.getFileName() != null
                && "classes".equalsIgnoreCase(normalized.getFileName().toString())
                && normalized.getParent() != null
                && normalized.getParent().getFileName() != null
                && "target".equalsIgnoreCase(normalized.getParent().getFileName().toString())
                && normalized.getParent().getParent() != null) {
            return normalized.getParent().getParent();
        }

        return normalized;
    }
}
