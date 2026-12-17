package com.example.platform.arch;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Map;

/**
 * 架构门禁（真实仓库包）：对 15 个业务模块逐一验证依赖方向与分层规则。
 *
 * <p>设计依据：ARCH-002 §4.1/§6/§19.5；模块划分.md §2/§3。
 * <p>有效门禁要求：本类通过 ≠ 规则有效；违规样本必须 FAIL 见 {@link ArchRulesNegativeTest}。
 */
class ModuleArchTest {

    private static final String BASE = "com.example.platform";
    private static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(BASE);
    }

    @Test
    void 业务模块只能依赖允许集合() {
        for (Map.Entry<String, java.util.List<String>> e : ModuleDependencyTable.allowed().entrySet()) {
            String module = e.getKey();
            ArchRule rule = ArchRules.moduleMayOnlyDependOnAllowedPackages(
                    BASE + "." + module,
                    ModuleDependencyTable.allowedPackagePrefixes(BASE, module));
            rule.allowEmptyShould(true).check(classes);
        }
    }

    @Test
    void common不得依赖业务模块() {
        String businessPattern = BASE + ".(" + String.join("|", ArchRules.BUSINESS_MODULES) + ")..";
        ArchRules.commonMustNotDependOnBusinessModules(BASE + ".common..", businessPattern)
                .allowEmptyShould(true)
                .check(classes);
    }

    @Test
    void 所有业务模块domain不得依赖框架() {
        for (String module : ArchRules.BUSINESS_MODULES) {
            ArchRules.domainMustNotDependOnFrameworks(BASE + "." + module + ".domain..")
                    .allowEmptyShould(true)
                    .check(classes);
            ArchRules.domainMustNotDependOnApplicationOrInfrastructure(BASE + "." + module)
                    .allowEmptyShould(true)
                    .check(classes);
        }
    }

    @Test
    void 所有业务模块api不得依赖infrastructure() {
        for (String module : ArchRules.BUSINESS_MODULES) {
            ArchRules.apiMustNotDependOnInfrastructure(BASE + "." + module + ".api..")
                    .allowEmptyShould(true)
                    .check(classes);
        }
    }
}