package br.pucrs.pulsepass.inventory;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** Regras de arquitetura hexagonal (RNF34). */
@AnalyzeClasses(
    packages = "br.pucrs.pulsepass.inventory",
    importOptions = ImportOption.DoNotIncludeTests.class)
class ArquiteturaTest {

  @ArchTest
  static final ArchRule dominioSemFramework =
      noClasses()
          .that()
          .resideInAPackage("..inventory.domain..")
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

  @ArchTest
  static final ArchRule aplicacaoNaoConheceAdaptadores =
      noClasses()
          .that()
          .resideInAPackage("..inventory.application..")
          .should()
          .dependOnClassesThat()
          .resideInAPackage("..inventory.adapters..");

  @ArchTest
  static final ArchRule semEscritaDiretaNoKafka =
      noClasses()
          .that()
          .resideInAPackage("br.pucrs.pulsepass.inventory..")
          .should()
          .dependOnClassesThat()
          .haveFullyQualifiedName("org.springframework.kafka.core.KafkaTemplate")
          .because("eventos de domínio só saem pela Transactional Outbox (RNF06)");
}
