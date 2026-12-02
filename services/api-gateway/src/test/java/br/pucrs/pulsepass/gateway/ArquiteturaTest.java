package br.pucrs.pulsepass.gateway;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** Regras de arquitetura hexagonal (RNF34). */
@AnalyzeClasses(
    packages = "br.pucrs.pulsepass.gateway",
    importOptions = ImportOption.DoNotIncludeTests.class)
class ArquiteturaTest {

  @ArchTest
  static final ArchRule dominioSemFramework =
      noClasses()
          .that()
          .resideInAPackage("..gateway.domain..")
          .should()
          .dependOnClassesThat()
          .resideInAnyPackage(
              "org.springframework..",
              "java.sql..",
              "org.apache.kafka..",
              "jakarta..",
              "com.fasterxml..",
              "..adapters..",
              "..application..");
}
