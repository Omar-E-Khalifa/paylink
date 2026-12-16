package com.uni.paylink.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Enforces ADR-0001 and ADR-0002.
 *
 * <p>PayLink is a modular monolith: one package per module. A module may import another module's
 * {@code service} and {@code dto}, never its {@code entity}, {@code repository},
 * {@code exception}, {@code enums}, {@code strategy} or {@code controller}, and there are no
 * cycles between modules. {@code Money} lives at the module root on purpose: it is the shared
 * kernel, so it never creates a module edge.
 */
class ModuleBoundaryTest {

    private static final String BASE = "com.uni.paylink.";

    private static final List<String> MODULES = List.of(
            "accounts", "wallet", "catalog", "payment", "integration",
            "fees", "notification", "fraud", "reconciliation", "platform");

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.uni.paylink");

    @Test
    void privatePackagesAreModulePrivate() {
        for (String module : MODULES) {
            ArchRule rule = noClasses()
                    .that().resideOutsideOfPackage(BASE + module + "..")
                    .should().dependOnClassesThat()
                    .resideInAnyPackage(
                            BASE + module + "..entity..",
                            BASE + module + "..repository..",
                            BASE + module + "..exception..",
                            BASE + module + "..enums..",
                            BASE + module + "..strategy..",
                            BASE + module + "..controller..")
                    .because("entity, repository, exception, enums, strategy and controller are "
                            + "module-private; publish what other modules need in service or dto");
            rule.check(CLASSES);
        }
    }

    @Test
    void modulesAreFreeOfCycles() {
        slices()
                .matching(BASE + "(*)..")
                .should().beFreeOfCycles()
                .because("a cycle between modules means the boundary is already broken")
                .check(CLASSES);
    }

    @Test
    void sharedKernelDoesNotImportAnyModule() {
        String[] modulePackages = MODULES.stream()
                .map(module -> BASE + module + "..")
                .toArray(String[]::new);
        noClasses()
                .that().resideInAPackage("com.uni.paylink")
                .should().dependOnClassesThat().resideInAnyPackage(modulePackages)
                .because("root contracts are the shared kernel; importing a module would create a cycle")
                .check(CLASSES);
    }
}
