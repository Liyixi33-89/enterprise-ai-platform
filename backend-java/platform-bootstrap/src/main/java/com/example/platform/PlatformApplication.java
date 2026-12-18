package com.example.platform;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Java Platform 启动类（组合根）。
 *
 * <p>模块结构真源：docs/02-系统架构/模块划分.md §1。
 * 组合根负责装配各模块的 Port 实现（ARCH-002 §3.2 platform-bootstrap）。
 *
 * <p>MyBatis Mapper 扫描与业务服务装配见 {@code bootstrap.config.PersistenceWiring}
 * （受 {@code platform.persistence.enabled} 开关控制）。
 */
@SpringBootApplication
public class PlatformApplication {

    public static void main(String[] args) {
        SpringApplication.run(PlatformApplication.class, args);
    }
}