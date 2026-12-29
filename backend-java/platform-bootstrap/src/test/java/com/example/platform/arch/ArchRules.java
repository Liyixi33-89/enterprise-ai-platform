package com.example.platform.arch;

import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * 架构门禁规则（ARCH-002 §4.1/§6/§3.3/§19.5；模块划分.md §2/§3/§4）。
 *
 * <p>规则以「包模式」参数化，便于对真实仓库包与违规反例包使用同一表达式，
 * 满足「ArchUnit 具备有效门禁（含违规样本 FAIL）」（ARCH-002 §22.4）。
 */
public final class ArchRules {

    /** Java 框架依赖包前缀（domain 不得依赖）。 */
    public static final String[] FRAMEWORK_PACKAGES = {
            "org.springframework..",
            "org.apache.ibatis..",
            "jakarta.persistence..",
            "jakarta.servlet..",
            "jakarta.validation..",
            "org.hibernate..",
            "io.jsonwebtoken..",
            "com.fasterxml..",
            "org.slf4j.."
    };

    /**
     * 非 domain 层（api / application / infrastructure）允许使用的框架包前缀。
     *
     * <p>ARCH-002 §4.1：api 使用 Spring Web / Validation；application 使用 Spring 事务；
     * infrastructure 使用 MyBatis / JWT / 密码哈希。domain 层仍由
     * {@link #domainMustNotDependOnFrameworks(String)} 禁止依赖任何框架。
     */
    public static final String[] ADAPTER_FRAMEWORK_PACKAGES = {
            "org.springframework..",
            "org.apache.ibatis..",
            "jakarta..",
            "io.jsonwebtoken..",
            "com.fasterxml..",
            "org.slf4j.."
    };

    /** 业务模块名（模块划分.md §1；不含 common / bootstrap）。 */
    public static final String[] BUSINESS_MODULES = {
            "tenant", "security", "user", "model", "prompt", "knowledge", "agent", "tool",
            "workflow", "file", "conversation", "task", "evaluation", "billing", "audit", "inbox",
            "outbox", "integration"
    };

    private ArchRules() {
    }

    /** Domain 不得依赖 Spring / MyBatis / JPA / Servlet 等框架（ARCH-002 §4.4；JAVA-001/002）。 */
    public static ArchRule domainMustNotDependOnFrameworks(String packagePattern) {
        return noClasses().that().resideInAPackage(packagePattern)
                .should().dependOnClassesThat().resideInAnyPackage(FRAMEWORK_PACKAGES);
    }

    /** Domain 只依赖 JDK 与本模块 domain（不得依赖 application / infrastructure 层）。 */
    public static ArchRule domainMustNotDependOnApplicationOrInfrastructure(String modulePackage) {
        return noClasses().that().resideInAPackage(modulePackage + ".domain..")
                .should().dependOnClassesThat()
                .resideInAnyPackage(modulePackage + ".application..", modulePackage + ".infrastructure..");
    }

    /** API 层（Controller）不得直接依赖 infrastructure（ARCH-002 §4.2：禁止直接调用 Mapper）。 */
    public static ArchRule apiMustNotDependOnInfrastructure(String packagePattern) {
        return noClasses().that().resideInAPackage(packagePattern)
                .should().dependOnClassesThat().resideInAPackage("..infrastructure..");
    }

    /** Application 层不得直接依赖 infrastructure（只能经 domain 定义的 Port，ARCH-002 §4.1 表）。 */
    public static ArchRule applicationMustNotDependOnInfrastructure(String modulePackage) {
        return noClasses().that().resideInAPackage(modulePackage + ".application..")
                .should().dependOnClassesThat().resideInAPackage(modulePackage + ".infrastructure..");
    }

    /** platform-common 不得依赖任何业务模块（ARCH-002 §3.3、§6.2、§19.5）。 */
    public static ArchRule commonMustNotDependOnBusinessModules(String commonPackage,
                                                               String businessPackagePattern) {
        return noClasses().that().resideInAPackage(commonPackage)
                .should().dependOnClassesThat().resideInAPackage(businessPackagePattern);
    }

    /**
     * 业务模块只能依赖自身与「模块划分.md §2 允许的模块集合 + common」。
     *
     * @param modulePackage 模块包前缀（如 com.example.platform.security）
     * @param allowedPackages 允许依赖的其他包前缀（含 common、allowed 业务模块和自身）
     */
    public static ArchRule moduleMayOnlyDependOnAllowedPackages(String modulePackage,
                                                                String... allowedPackages) {
        return classes().that().resideInAPackage(modulePackage + "..")
                .should().onlyDependOnClassesThat()
                .resideInAnyPackage(concat(allowedPackages,
                        concat(new String[]{"java..", "javax..", "jakarta.annotation.."},
                                ADAPTER_FRAMEWORK_PACKAGES)));
    }

    static String[] concat(String[] allowed, String... extra) {
        String[] out = new String[allowed.length + extra.length];
        System.arraycopy(allowed, 0, out, 0, allowed.length);
        System.arraycopy(extra, 0, out, allowed.length, extra.length);
        return out;
    }
}