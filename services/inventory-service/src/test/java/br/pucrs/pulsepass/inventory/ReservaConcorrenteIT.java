package br.pucrs.pulsepass.inventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import br.pucrs.pulsepass.commons.web.ApiException;
import br.pucrs.pulsepass.inventory.application.ConsultarCatalogo;
import br.pucrs.pulsepass.inventory.application.GerenciarEvento;
import br.pucrs.pulsepass.inventory.application.GerirReserva;
import br.pucrs.pulsepass.inventory.application.ReservarAssentos;
import br.pucrs.pulsepass.inventory.application.Visoes.AssentoView;
import br.pucrs.pulsepass.inventory.application.Visoes.NovoEvento;
import br.pucrs.pulsepass.inventory.application.Visoes.ReservaView;
import br.pucrs.pulsepass.inventory.domain.Setor;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Integração com PostgreSQL, Kafka e Redis reais (Testcontainers, RNF31). Prova o zero overselling
 * (RNF01), a atomicidade tudo-ou-nada (RNF02), a expiração (RNF03) e a Outbox (RNF06).
 */
@SpringBootTest(
    properties = {
      "pulsepass.security.jwk-set-uri=http://localhost:1/certs",
      "pulsepass.security.issuer=",
      "pulsepass.expiracao.intervalo-ms=3600000",
      "spring.kafka.admin.auto-create=true"
    })
@Testcontainers
class ReservaConcorrenteIT {

  @Container @ServiceConnection
  static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16.4-alpine");

  @Container @ServiceConnection
  static KafkaContainer kafka = new KafkaContainer("apache/kafka:3.8.0");

  @Container
  @ServiceConnection(name = "redis")
  static GenericContainer<?> redis =
      new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);

  @Autowired GerenciarEvento eventos;
  @Autowired ConsultarCatalogo catalogo;
  @Autowired ReservarAssentos reservar;
  @Autowired GerirReserva gerir;
  @Autowired JdbcClient jdbc;

  UUID organizador;
  UUID eventoId;
  UUID setorId;
  List<AssentoView> assentos;

  @BeforeEach
  void criarEventoPublicado() {
    organizador = UUID.randomUUID();
    Instant agora = Instant.now();
    eventoId =
        eventos.criar(
            organizador,
            new NovoEvento(
                "Show IT",
                "desc",
                "Arena",
                "Porto Alegre",
                "Show",
                null,
                agora.plus(Duration.ofDays(30))));
    setorId =
        eventos.adicionarSetor(eventoId, organizador, "Cadeira A", Setor.Tipo.NUMERADO, 2, 5, 0);
    eventos.adicionarLote(
        eventoId,
        organizador,
        setorId,
        "1º lote",
        15000,
        10,
        agora.minusSeconds(3600),
        agora.plus(Duration.ofDays(29)));
    eventos.publicar(eventoId, organizador);
    assentos = catalogo.mapa(eventoId, setorId);
  }

  @Test
  void duzentosCompradoresNoMesmoAssentoGeramUmaUnicaReserva() throws Exception {
    UUID disputado = assentos.get(0).id();
    int compradores = 200;
    ExecutorService pool = Executors.newFixedThreadPool(32);
    CountDownLatch largada = new CountDownLatch(1);
    List<Future<Boolean>> resultados = new ArrayList<>();
    for (int i = 0; i < compradores; i++) {
      Callable<Boolean> tarefa =
          () -> {
            largada.await();
            try {
              reservar.executar(
                  new ReservarAssentos.Comando(
                      UUID.randomUUID(), UUID.randomUUID(), eventoId, List.of(disputado)));
              return true;
            } catch (ApiException e) {
              assertThat(e.codigo()).isEqualTo("ASSENTO_INDISPONIVEL");
              return false;
            }
          };
      resultados.add(pool.submit(tarefa));
    }
    largada.countDown();
    int sucessos = 0;
    for (Future<Boolean> f : resultados) {
      if (f.get()) {
        sucessos++;
      }
    }
    pool.shutdown();

    assertThat(sucessos).isEqualTo(1);
    assertThat(estadoAssento(disputado)).isEqualTo("RESERVADO");
    assertThat(
            jdbc.sql("SELECT count(*) FROM reserva WHERE evento_id = :e")
                .param("e", eventoId)
                .query(Integer.class)
                .single())
        .isEqualTo(1);
    assertThat(
            jdbc.sql("SELECT reservados FROM lote WHERE setor_id = :s")
                .param("s", setorId)
                .query(Integer.class)
                .single())
        .isEqualTo(1);
  }

  @Test
  void reservaComVariosAssentosEhTudoOuNada() {
    UUID a = assentos.get(1).id();
    UUID b = assentos.get(2).id();
    reservar.executar(
        new ReservarAssentos.Comando(UUID.randomUUID(), UUID.randomUUID(), eventoId, List.of(b)));
    assertThatThrownBy(
            () ->
                reservar.executar(
                    new ReservarAssentos.Comando(
                        UUID.randomUUID(), UUID.randomUUID(), eventoId, List.of(a, b))))
        .isInstanceOf(ApiException.class);
    assertThat(estadoAssento(a)).isEqualTo("DISPONIVEL"); // nada ficou parcialmente reservado
  }

  @Test
  void reservaEhIdempotentePorPedido() {
    UUID pedido = UUID.randomUUID();
    var cmd =
        new ReservarAssentos.Comando(
            pedido, UUID.randomUUID(), eventoId, List.of(assentos.get(3).id()));
    ReservaView r1 = reservar.executar(cmd);
    ReservaView r2 = reservar.executar(cmd);
    assertThat(r2.id()).isEqualTo(r1.id());
    assertThat(r1.totalCentavos()).isEqualTo(15000);
    assertThat(Duration.between(r1.criadaEm(), r1.expiraEm())).isEqualTo(Duration.ofMinutes(10));
  }

  @Test
  void expiracaoDevolveAssentosEConfirmacaoTardiaFalha() {
    UUID pedido = UUID.randomUUID();
    UUID assento = assentos.get(4).id();
    ReservaView r =
        reservar.executar(
            new ReservarAssentos.Comando(pedido, UUID.randomUUID(), eventoId, List.of(assento)));
    // Simula a passagem dos 10 minutos
    jdbc.sql("UPDATE reserva SET expira_em = now() - interval '1 second' WHERE id = :id")
        .param("id", r.id())
        .update();

    assertThat(gerir.expirarVencidas(100)).isEqualTo(1);
    assertThat(estadoAssento(assento)).isEqualTo("DISPONIVEL");
    assertThatThrownBy(() -> gerir.confirmar(r.id(), pedido))
        .isInstanceOf(ApiException.class)
        .extracting(e -> ((ApiException) e).codigo())
        .isEqualTo("RESERVA_EXPIRADA");
    assertThat(gerir.expirarVencidas(100)).isZero(); // idempotente
    assertThat(
            jdbc.sql("SELECT count(*) FROM outbox WHERE tipo = 'ReservaExpirada'")
                .query(Integer.class)
                .single())
        .isGreaterThanOrEqualTo(1);
  }

  @Test
  void confirmacaoNoPrazoVendeEPublicaPelaOutbox() {
    UUID pedido = UUID.randomUUID();
    UUID assento = assentos.get(5).id();
    ReservaView r =
        reservar.executar(
            new ReservarAssentos.Comando(pedido, UUID.randomUUID(), eventoId, List.of(assento)));
    ReservaView c = gerir.confirmar(r.id(), pedido);
    assertThat(c.estado()).isEqualTo("CONFIRMADA");
    assertThat(estadoAssento(assento)).isEqualTo("VENDIDO");
    assertThat(gerir.confirmar(r.id(), pedido).estado()).isEqualTo("CONFIRMADA");
    // Reserva confirmada nunca expira
    jdbc.sql("UPDATE reserva SET expira_em = now() - interval '1 second' WHERE id = :id")
        .param("id", r.id())
        .update();
    assertThat(gerir.expirarVencidas(100)).isZero();
    assertThat(estadoAssento(assento)).isEqualTo("VENDIDO");

    // O relay publica tudo no Kafka real
    await()
        .atMost(Duration.ofSeconds(30))
        .untilAsserted(
            () ->
                assertThat(
                        jdbc.sql("SELECT count(*) FROM outbox WHERE publicado_em IS NULL")
                            .query(Integer.class)
                            .single())
                    .isZero());
  }

  private String estadoAssento(UUID id) {
    return jdbc.sql("SELECT estado FROM assento WHERE id = :id")
        .param("id", id)
        .query(String.class)
        .single();
  }
}
