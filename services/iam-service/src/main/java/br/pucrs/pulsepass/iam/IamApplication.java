package br.pucrs.pulsepass.iam;

import br.pucrs.pulsepass.commons.kafka.KafkaErrorHandlingConfig;
import br.pucrs.pulsepass.commons.outbox.OutboxConfig;
import br.pucrs.pulsepass.commons.security.ClientCredentialsTokenProvider;
import br.pucrs.pulsepass.commons.security.SegurancaPadrao;
import br.pucrs.pulsepass.commons.web.ApiExceptionHandler;
import br.pucrs.pulsepass.iam.domain.CifraSessao;
import java.security.SecureRandom;
import java.time.Clock;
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
import org.springframework.web.client.RestClient;

/** IAM Service: BFF de autenticação, organizadores, papéis e auditoria (módulo 1). */
@SpringBootApplication
@Import({
  OutboxConfig.class,
  KafkaErrorHandlingConfig.class,
  SegurancaPadrao.class,
  ApiExceptionHandler.class
})
public class IamApplication {

  private static final Logger LOG = LoggerFactory.getLogger(IamApplication.class);

  public static void main(String[] args) {
    SpringApplication.run(IamApplication.class, args);
  }

  @Bean
  SecurityFilterChain seguranca(HttpSecurity http, JwtDecoder decoder) throws Exception {
    return SegurancaPadrao.cadeia(http, decoder, "/auth/**");
  }

  /** Conta de serviço do IAM para a Admin API do Keycloak (papéis, logout de usuário). */
  @Bean
  ClientCredentialsTokenProvider contaServico(
      RestClient.Builder builder,
      Clock clock,
      @Value("${pulsepass.keycloak.url-interna}") String urlInterna,
      @Value("${pulsepass.keycloak.realm:pulsepass}") String realm,
      @Value("${pulsepass.keycloak.client-id}") String clientId,
      @Value("${pulsepass.keycloak.client-secret}") String clientSecret) {
    return new ClientCredentialsTokenProvider(
        builder,
        urlInterna + "/realms/" + realm + "/protocol/openid-connect/token",
        clientId,
        clientSecret,
        clock);
  }

  /**
   * Chave AES-256 das sessões ({@code IAM_SESSAO_CHAVE}, base64 de 32 bytes). Sem ela, gera uma
   * chave efêmera: as sessões deixam de valer quando o serviço reinicia (aceitável só em dev).
   */
  @Bean
  CifraSessao cifraSessao(@Value("${pulsepass.iam.chave-sessao:}") String chave) {
    if (chave.isBlank()) {
      byte[] b = new byte[32];
      new SecureRandom().nextBytes(b);
      LOG.warn(
          "IAM_SESSAO_CHAVE não definida: usando chave efêmera (sessões perdidas ao reiniciar)");
      return new CifraSessao(b);
    }
    return new CifraSessao(Base64.getDecoder().decode(chave.trim()));
  }
}
