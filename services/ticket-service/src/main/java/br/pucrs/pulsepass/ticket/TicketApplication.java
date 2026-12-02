package br.pucrs.pulsepass.ticket;

import br.pucrs.pulsepass.commons.kafka.EnvelopeParser;
import br.pucrs.pulsepass.commons.kafka.KafkaErrorHandlingConfig;
import br.pucrs.pulsepass.commons.outbox.OutboxConfig;
import br.pucrs.pulsepass.commons.security.SegurancaPadrao;
import br.pucrs.pulsepass.commons.web.ApiExceptionHandler;
import br.pucrs.pulsepass.ticket.domain.AssinadorEd25519;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Base64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;

/** Ticket Service: emissão de ingressos, PDF, QR assinado, e-mail e validação (módulo 4). */
@SpringBootApplication
@Import({
  OutboxConfig.class,
  KafkaErrorHandlingConfig.class,
  SegurancaPadrao.class,
  ApiExceptionHandler.class
})
public class TicketApplication {

  private static final Logger LOG = LoggerFactory.getLogger(TicketApplication.class);

  public static void main(String[] args) {
    SpringApplication.run(TicketApplication.class, args);
  }

  @Bean
  SecurityFilterChain seguranca(HttpSecurity http, JwtDecoder decoder) throws Exception {
    return SegurancaPadrao.cadeia(http, decoder);
  }

  @Bean
  EnvelopeParser envelopeParser(ObjectMapper mapper) {
    return new EnvelopeParser(mapper);
  }

  /**
   * Chave de assinatura dos QR Codes (RNF22). Usa a semente de {@code TICKET_QR_SEED} (base64, 32
   * bytes); sem ela, gera uma semente aleatória e a guarda no volume de PDFs, para que reinícios
   * não invalidem ingressos já emitidos. Nunca é versionada.
   */
  @Bean
  AssinadorEd25519 assinador(
      @Value("${pulsepass.qr.semente:}") String semente,
      @Value("${pulsepass.pdf.diretorio:./dados}") String diretorio)
      throws IOException {
    if (!semente.isBlank()) {
      return AssinadorEd25519.deSemente(Base64.getDecoder().decode(semente.trim()));
    }
    Path arquivo = Path.of(diretorio, "chaves", "qr-ed25519.seed");
    if (Files.exists(arquivo)) {
      return AssinadorEd25519.deSemente(
          Base64.getDecoder().decode(Files.readString(arquivo).trim()));
    }
    byte[] nova = new byte[32];
    new SecureRandom().nextBytes(nova);
    Files.createDirectories(arquivo.getParent());
    Files.writeString(arquivo, Base64.getEncoder().encodeToString(nova));
    try {
      Files.setPosixFilePermissions(arquivo, PosixFilePermissions.fromString("rw-------"));
    } catch (UnsupportedOperationException ignorado) {
      // sistema de arquivos sem POSIX (Windows)
    }
    LOG.warn("TICKET_QR_SEED não definida: semente gerada e guardada em {}", arquivo);
    return AssinadorEd25519.deSemente(nova);
  }
}
