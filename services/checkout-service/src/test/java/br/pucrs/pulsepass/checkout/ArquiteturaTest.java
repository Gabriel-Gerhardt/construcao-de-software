package br.pucrs.pulsepass.checkout;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** Regras de arquitetura hexagonal (RNF34). */
@AnalyzeClasses(
    packages = "br.pucrs.pulsepass.checkout",
    importOptions = ImportOption.DoNotIncludeTests.class)
class ArquiteturaTest {

  @ArchTest
  static final ArchRule dominioSemFramework =
      noClasses()
          .that()
          .resideInAPackage("..checkout.domain..")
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
          .resideInAPackage("..checkout.application..")
          .should()
          .dependOnClassesThat()
          .resideInAPackage("..checkout.adapters..");

  @ArchTest
  static final ArchRule semEscritaDiretaNoKafka =
      noClasses()
          .that()
          .resideInAPackage("br.pucrs.pulsepass.checkout..")
          .should()
          .dependOnClassesThat()
          .haveFullyQualifiedName("org.springframework.kafka.core.KafkaTemplate")
          .because("eventos de domínio só saem pela Transactional Outbox (RNF06)");
}
