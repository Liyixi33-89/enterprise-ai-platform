package com.example.platform.arch;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 模块允许依赖表（真源：docs/02-系统架构/模块划分.md §2）。
 *
 * <p>所有模块都隐含允许依赖 platform-common；本表只记录业务模块之间的编译层依赖。
 */
public final class ModuleDependencyTable {

    public static final String BASE = "com.example.platform";

    /** 业务模块 -> 允许依赖的业务模块（不含自身与 common；自身与 common 自动加入）。 */
    private static final Map<String, List<String>> ALLOWED = new LinkedHashMap<>();

    static {
        ALLOWED.put("tenant", List.of());
        ALLOWED.put("security", List.of("tenant"));
        ALLOWED.put("user", List.of("security"));
        ALLOWED.put("model", List.of("security"));
        ALLOWED.put("prompt", List.of("security"));
        ALLOWED.put("knowledge", List.of("security"));
        ALLOWED.put("tool", List.of("security"));
        ALLOWED.put("agent", List.of("model", "prompt", "tool", "knowledge"));
        ALLOWED.put("workflow", List.of("model", "prompt", "tool", "knowledge"));
        ALLOWED.put("file", List.of("security"));
        ALLOWED.put("conversation", List.of("security"));
        ALLOWED.put("task", List.of("security"));
        ALLOWED.put("evaluation", List.of("security"));
        ALLOWED.put("billing", List.of("security"));
        ALLOWED.put("audit", List.of());
        // 基础设施组件（platform-inbox）：只依赖 common，唯一维护 platform_inbox 物理表
        ALLOWED.put("inbox", List.of());
        // 基础设施组件（platform-outbox）：只依赖 common，唯一维护 platform_outbox 物理表
        ALLOWED.put("outbox", List.of());
        ALLOWED.put("integration", List.of("task", "billing", "audit"));
    }

    private ModuleDependencyTable() {
    }

    public static Map<String, List<String>> allowed() {
        return Map.copyOf(ALLOWED);
    }

    /** 返回某模块允许依赖的包前缀（含自身、common 及 java 标准库由规则统一追加）。 */
    public static String[] allowedPackagePrefixes(String base, String module) {
        List<String> allowed = ALLOWED.get(module);
        if (allowed == null) {
            throw new IllegalArgumentException("unknown module: " + module);
        }
        String[] out = new String[allowed.size() + 2];
        out[0] = base + "." + module + "..";
        out[1] = base + ".common..";
        for (int i = 0; i < allowed.size(); i++) {
            out[i + 2] = base + "." + allowed.get(i) + "..";
        }
        return out;
    }
}