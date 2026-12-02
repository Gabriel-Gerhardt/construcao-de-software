package br.pucrs.pulsepass.telemetry;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** Regras de arquitetura hexagonal (RNF34). */
@AnalyzeClasses(
    packages = "br.pucrs.pulsepass.telemetry",
    importOptions = ImportOption.DoNotIncludeTests.class)
class ArquiteturaTest {

  @ArchTest
  static final ArchRule dominioSemFramework =
      noClasses()
          .that()
          .resideInAPackage("..telemetry.domain..")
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
          .resideInAPackage("..telemetry.application..")
          .should()
          .dependOnClassesThat()
          .resideInAPackage("..telemetry.adapters..");

  @ArchTest
  static final ArchRule kafkaSoNoAdaptadorDeNavegacao =
      noClasses()
          .that()
          .resideInAPackage("br.pucrs.pulsepass.telemetry..")
          .and()
          .resideOutsideOfPackage("..adapters.out.kafka..")
          .should()
          .dependOnClassesThat()
          .haveFullyQualifiedName("org.springframework.kafka.core.KafkaTemplate")
          .because("só a navegação sai direto no Kafka (documento 3, seção 3.2.1)");
}
