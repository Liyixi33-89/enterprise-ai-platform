package com.example.platform.arch.fixtures.violation.domain;

import org.springframework.stereotype.Service;

/**
 * 故意违规反例（ArchUnit 必须拦住）：
 * domain 层依赖 Spring 框架（违反 ARCH-002 §4.4 / AI-RULE-JAVA-001/002）。
 */
@Service
public class BadDomainService {
}