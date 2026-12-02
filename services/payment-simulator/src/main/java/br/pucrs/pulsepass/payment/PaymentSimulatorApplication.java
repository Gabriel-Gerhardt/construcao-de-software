package br.pucrs.pulsepass.payment;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Simulador do gateway financeiro. Fica fora da fronteira lógica do PulsePass (C1) e existe só para
 * a integração do Checkout ser exercitada com falhas, atrasos e idempotência (ADR-003).
 */
@SpringBootApplication
public class PaymentSimulatorApplication {

  public static void main(String[] args) {
    SpringApplication.run(PaymentSimulatorApplication.class, args);
  }
}
