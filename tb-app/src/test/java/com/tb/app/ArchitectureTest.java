package com.tb.app;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

class ArchitectureTest {
    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.tb");

    @Test
    void commonDoesNotDependOnBusinessModules() {
        ArchRule rule = noClasses().that().resideInAPackage("com.tb.common..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.tb.user..", "com.tb.shop..", "com.tb.catalog..", "com.tb.trade..",
                        "com.tb.payment..", "com.tb.refund..", "com.tb.notification..", "com.tb.admin..");
        rule.check(CLASSES);
    }

    @Test
    void controllersDoNotUseRepositories() {
        ArchRule rule = noClasses().that().resideInAPackage("com.tb..controller..")
                .should().dependOnClassesThat().resideInAPackage("com.tb..repository..");
        rule.check(CLASSES);
    }

    @Test
    void domainAndDtoDoNotUseFloatingPointMoney() {
        ArchRule rule = noClasses().that().resideInAPackage("com.tb..domain..")
                .or().resideInAPackage("com.tb..dto..")
                .should().dependOnClassesThat().haveFullyQualifiedName("java.math.BigDecimal");
        rule.check(CLASSES);
    }
}
