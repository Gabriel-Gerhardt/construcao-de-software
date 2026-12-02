package br.pucrs.pulsepass.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import br.pucrs.pulsepass.commons.events.Topicos;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.Type;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Do Kafka até o navegador: eventos publicados no broker real chegam por STOMP ao mapa público e só
 * à fila pessoal do dono do pedido (US20, US28).
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "pulsepass.security.jwk-set-uri=http://localhost:1/certs")
@Testcontainers
class TempoRealIT {

  @Container @ServiceConnection
  static KafkaContainer kafka = new KafkaContainer("apache/kafka:3.8.0");

  /** Decodificador de teste: o token {@code user-<uuid>} vale como JWT daquele usuário. */
  @TestConfiguration
  static class JwtDeTeste {
    @Bean
    @Primary
    JwtDecoder jwtDeTeste() {
      return token -> {
        if (!token.startsWith("user-")) {
          throw new BadJwtException("inválido");
        }
        return Jwt.withTokenValue(token)
            .header("alg", "none")
            .subject(token.substring(5))
            .issuedAt(Instant.now())
            .expiresAt(Instant.now().plusSeconds(300))
            .build();
      };
    }
  }

  @LocalServerPort int porta;
  @Autowired KafkaTemplate<String, String> kafkaTemplate;
  @Autowired ObjectMapper mapper;

  final UUID evento = UUID.randomUUID();
  final UUID comprador = UUID.randomUUID();

  @Test
  void mapaPublicoEFilaPessoal() throws Exception {
    BlockingQueue<Map<String, Object>> mapa = new LinkedBlockingQueue<>();
    BlockingQueue<Map<String, Object>> doComprador = new LinkedBlockingQueue<>();
    BlockingQueue<Map<String, Object>> deOutro = new LinkedBlockingQueue<>();

    StompSession anonimo = conectar(null);
    anonimo.subscribe("/topic/eventos/" + evento + "/assentos", coletor(mapa));
    StompSession dono = conectar("user-" + comprador);
    dono.subscribe("/user/queue/pedidos", coletor(doComprador));
    StompSession outro = conectar("user-" + UUID.randomUUID());
    outro.subscribe("/user/queue/pedidos", coletor(deOutro));

    // O consumidor lê do fim do tópico: reenvia até a primeira mensagem chegar.
    String assento = UUID.randomUUID().toString();
    Map<String, Object> primeira = null;
    for (int i = 0; i < 30 && primeira == null; i++) {
      publicar(
          Topicos.INVENTARIO_RESERVAS,
          "ReservaCriada",
          Map.of("eventoId", evento.toString(), "assentos", List.of(assento)));
      primeira = mapa.poll(2, TimeUnit.SECONDS);
    }
    assertThat(primeira).isNotNull();
    assertThat(primeira.get("estado")).isEqualTo("RESERVADO");
    assertThat(primeira.get("assentos")).isEqualTo(List.of(assento));
    mapa.clear();

    publicar(
        Topicos.INVENTARIO_RESERVAS,
        "ReservaExpirada",
        Map.of("eventoId", evento.toString(), "assentos", List.of(assento)));
    Map<String, Object> exp = mapa.poll(10, TimeUnit.SECONDS);
    assertThat(exp).isNotNull();
    assertThat(exp.get("estado")).isEqualTo("DISPONIVEL");

    UUID pedido = UUID.randomUUID();
    publicar(
        Topicos.CHECKOUT_PEDIDOS,
        "PagamentoConfirmado",
        Map.of(
            "pedidoId",
            pedido.toString(),
            "compradorId",
            comprador.toString(),
            "eventoId",
            evento.toString(),
            "estado",
            "PAGO"));
    Map<String, Object> aviso = doComprador.poll(10, TimeUnit.SECONDS);
    assertThat(aviso).isNotNull();
    assertThat(aviso.get("tipo")).isEqualTo("PagamentoConfirmado");
    assertThat(aviso.get("estado")).isEqualTo("PAGO");
    assertThat(deOutro.poll(2, TimeUnit.SECONDS)).isNull();

    publicar(
        Topicos.INGRESSOS,
        "IngressoEmitido",
        Map.of(
            "ingressoId",
            UUID.randomUUID().toString(),
            "pedidoId",
            pedido.toString(),
            "titularId",
            comprador.toString(),
            "eventoId",
            evento.toString()));
    Map<String, Object> ingresso = doComprador.poll(10, TimeUnit.SECONDS);
    assertThat(ingresso).isNotNull();
    assertThat(ingresso.get("tipo")).isEqualTo("IngressoEmitido");
  }

  @Test
  void tokenInvalidoNaoConecta() {
    assertThatThrownBy(() -> conectar("forjado")).isNotNull();
  }

  private StompSession conectar(String token) throws Exception {
    WebSocketStompClient cliente = new WebSocketStompClient(new StandardWebSocketClient());
    cliente.setMessageConverter(new MappingJackson2MessageConverter());
    StompHeaders cab = new StompHeaders();
    if (token != null) {
      cab.add("Authorization", "Bearer " + token);
    }
    return cliente
        .connectAsync(
            "ws://localhost:" + porta + "/ws",
            new WebSocketHttpHeaders(),
            cab,
            new StompSessionHandlerAdapter() {})
        .get(5, TimeUnit.SECONDS);
  }

  private static StompFrameHandler coletor(BlockingQueue<Map<String, Object>> fila) {
    return new StompFrameHandler() {
      @Override
      public Type getPayloadType(StompHeaders headers) {
        return Map.class;
      }

      @Override
      @SuppressWarnings("unchecked")
      public void handleFrame(StompHeaders headers, Object payload) {
        fila.add((Map<String, Object>) payload);
      }
    };
  }

  private void publicar(String topico, String tipo, Map<String, Object> dados) throws Exception {
    Map<String, Object> env = new LinkedHashMap<>();
    env.put("eventId", UUID.randomUUID().toString());
    env.put("tipo", tipo);
    env.put("schemaVersion", 1);
    env.put("ocorridoEm", Instant.now().toString());
    env.put("produtor", "teste");
    env.put("agregadoId", evento.toString());
    env.put("agregadoVersao", 1);
    env.put("dados", dados);
    kafkaTemplate.send(topico, evento.toString(), mapper.writeValueAsString(env)).get();
  }
}
