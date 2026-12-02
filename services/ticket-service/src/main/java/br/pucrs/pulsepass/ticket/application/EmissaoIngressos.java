package br.pucrs.pulsepass.ticket.application;

import br.pucrs.pulsepass.commons.events.DomainEvent;
import br.pucrs.pulsepass.commons.events.EventEnvelope;
import br.pucrs.pulsepass.commons.events.Topicos;
import br.pucrs.pulsepass.commons.events.UuidV7;
import br.pucrs.pulsepass.commons.outbox.InboxGuard;
import br.pucrs.pulsepass.commons.outbox.OutboxWriter;
import br.pucrs.pulsepass.ticket.application.port.Portas.ArmazenamentoPdf;
import br.pucrs.pulsepass.ticket.application.port.Portas.EventoProjecao;
import br.pucrs.pulsepass.ticket.application.port.Portas.GeradorPdf;
import br.pucrs.pulsepass.ticket.application.port.Portas.Ingresso;
import br.pucrs.pulsepass.ticket.application.port.Portas.IngressoRepositorio;
import br.pucrs.pulsepass.ticket.application.port.Portas.JobPdf;
import br.pucrs.pulsepass.ticket.application.port.Portas.NovoIngresso;
import br.pucrs.pulsepass.ticket.domain.AssinadorEd25519;
import br.pucrs.pulsepass.ticket.domain.QrIngresso;
import br.pucrs.pulsepass.ticket.domain.Validacao;
import com.fasterxml.jackson.databind.JsonNode;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * {@code RegistrarEmissao} + {@code PdfJobWorker} (documento 1, seção 1.4.3; documento 3, seção
 * 3.7). Um ingresso por item de pedido, mesmo com reentrega do evento (RNF07, I8).
 */
@Service
public class EmissaoIngressos {

  public static final String GRUPO_EMISSAO = "tkt-emissao";
  static final int MAX_TENTATIVAS = 3;
  private static final Logger LOG = LoggerFactory.getLogger(EmissaoIngressos.class);

  private final IngressoRepositorio repo;
  private final InboxGuard inbox;
  private final OutboxWriter outbox;
  private final GeradorPdf gerador;
  private final ArmazenamentoPdf armazenamento;
  private final AssinadorEd25519 assinador;
  private final TransactionTemplate tx;
  private final Clock clock;
  private final MeterRegistry metricas;

  public EmissaoIngressos(
      IngressoRepositorio repo,
      InboxGuard inbox,
      OutboxWriter outbox,
      GeradorPdf gerador,
      ArmazenamentoPdf armazenamento,
      AssinadorEd25519 assinador,
      PlatformTransactionManager txm,
      Clock clock,
      MeterRegistry metricas) {
    this.repo = repo;
    this.inbox = inbox;
    this.outbox = outbox;
    this.gerador = gerador;
    this.armazenamento = armazenamento;
    this.assinador = assinador;
    this.tx = new TransactionTemplate(txm);
    this.clock = clock;
    this.metricas = metricas;
  }

  /**
   * Consome {@code PagamentoConfirmado}: Inbox + ingressos PENDENTE + jobs na mesma transação.
   *
   * @return quantidade de ingressos criados (0 em duplicata)
   */
  public int registrar(EventEnvelope ev) {
    Integer criados =
        tx.execute(
            s -> {
              if (!inbox.primeiraVez(GRUPO_EMISSAO, ev.eventId())) {
                metricas.counter("eventos_duplicados_total", "grupo", GRUPO_EMISSAO).increment();
                return 0;
              }
              UUID pedidoId = ev.uuid("pedidoId");
              UUID eventoId = ev.uuid("eventoId");
              UUID titular = ev.uuid("compradorId");
              String nome = texto(ev.dados(), "titularNome");
              String email = texto(ev.dados(), "titularEmail");
              int n = 0;
              for (JsonNode item : ev.dados().path("itens")) {
                UUID id = UuidV7.gerar(clock);
                if (repo.inserirComJob(
                    new NovoIngresso(
                        id,
                        UUID.fromString(item.get("itemPedidoId").asText()),
                        pedidoId,
                        eventoId,
                        titular,
                        nome,
                        email,
                        item.get("descricao").asText(),
                        Validacao.codigo(id)))) {
                  n++;
                }
              }
              return n;
            });
    return criados == null ? 0 : criados;
  }

  /** Processa jobs de PDF pendentes (gera, grava, marca EMITIDO, Outbox IngressoEmitido). */
  public int processarJobs(int limite) {
    Integer feitos =
        tx.execute(
            s -> {
              List<JobPdf> jobs = repo.travarJobsPendentes(limite);
              int ok = 0;
              for (JobPdf job : jobs) {
                try {
                  emitir(job.ingressoId());
                  ok++;
                } catch (RuntimeException e) {
                  LOG.warn(
                      "Falha ao gerar PDF do ingresso {} (tentativa {}): {}",
                      job.ingressoId(),
                      job.tentativas() + 1,
                      e.getMessage());
                  repo.registrarFalhaJob(job.ingressoId(), e.getMessage(), MAX_TENTATIVAS);
                  if (job.tentativas() + 1 >= MAX_TENTATIVAS) {
                    metricas.counter("ingresso_pdf_falhas_total").increment();
                  }
                }
              }
              return ok;
            });
    return feitos == null ? 0 : feitos;
  }

  private void emitir(UUID ingressoId) {
    Ingresso i = repo.buscar(ingressoId).orElseThrow();
    Instant emitidoEm = Instant.now(clock).truncatedTo(ChronoUnit.MILLIS);
    QrIngresso qr = assinador.assinar(i.id(), i.eventoId(), emitidoEm);
    Optional<EventoProjecao> ev = repo.evento(i.eventoId());
    String eventoNome = ev.map(EventoProjecao::nome).orElse("Evento PulsePass");
    String local = ev.map(e -> juntar(e.localNome(), e.cidade())).orElse("");
    byte[] pdf =
        gerador.gerar(
            new GeradorPdf.DadosIngresso(
                i.id(),
                i.codigo(),
                eventoNome,
                ev.map(EventoProjecao::inicio).orElse(null),
                local,
                i.setorAssento(),
                i.titularNome(),
                emitidoEm,
                qr.conteudo()));
    // O arquivo é sobrescrito numa nova tentativa (mesmo ingressoId); o estado só muda depois.
    String caminho = armazenamento.gravar(i.id(), pdf);
    repo.marcarEmitido(i.id(), emitidoEm, qr.conteudo(), caminho);
    Map<String, Object> dados = new LinkedHashMap<>();
    dados.put("ingressoId", i.id().toString());
    dados.put("pedidoId", i.pedidoId().toString());
    dados.put("eventoId", i.eventoId().toString());
    dados.put("titularId", i.titularId().toString());
    dados.put("codigo", i.codigo());
    dados.put("setorAssento", i.setorAssento());
    dados.put("emitidoEm", emitidoEm.toString());
    outbox.gravar(
        new DomainEvent(
            Topicos.INGRESSOS,
            i.id().toString(),
            "IngressoEmitido",
            i.id(),
            2,
            i.pedidoId(),
            dados));
    metricas.counter("ingressos_emitidos_total").increment();
  }

  private static String texto(JsonNode n, String campo) {
    JsonNode v = n.get(campo);
    return v == null || v.isNull() ? "" : v.asText();
  }

  private static String juntar(String a, String b) {
    if (a == null || a.isBlank()) {
      return b == null ? "" : b;
    }
    return b == null || b.isBlank() ? a : a + " · " + b;
  }
}
