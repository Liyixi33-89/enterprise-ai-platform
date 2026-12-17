package com.example.platform.arch;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 架构门禁反向验证：故意违规样本必须被同一条规则拦截 FAIL。
 *
 * <p>设计依据：ARCH-002 §19.5 / §22.4「ArchUnit 具备有效门禁（含违规样本 FAIL）」。
 * <p>反例包：{@code com.example.platform.arch.fixtures.violation.**}（仅 test 源，不进生产）。
 */
class ArchRulesNegativeTest {

    private static final String FIX = "com.example.platform.arch.fixtures.violation";
    private static JavaClasses fixtures;

    @BeforeAll
    static void importFixtures() {
        fixtures = new ClassFileImporter().importPackages(FIX);
    }

    @Test
    void domain依赖框架必须被拦截() {
        ArchRule rule = ArchRules.domainMustNotDependOnFrameworks(FIX + ".domain..");
        assertViolated(rule);
    }

    @Test
    void api直接依赖infrastructure必须被拦截() {
        ArchRule rule = ArchRules.apiMustNotDependOnInfrastructure(FIX + ".api..");
        assertViolated(rule);
    }

    @Test
    void common依赖业务模块必须被拦截() {
        ArchRule rule = ArchRules.commonMustNotDependOnBusinessModules(
                FIX + ".common..", FIX + ".business..");
        assertViolated(rule);
    }

    private void assertViolated(ArchRule rule) {
        AssertionError error = assertThrows(AssertionError.class, () -> rule.check(fixtures),
                "违规样本未被拦截，规则无效");
        assertTrue(error.getMessage() != null && !error.getMessage().isBlank());
    }
}