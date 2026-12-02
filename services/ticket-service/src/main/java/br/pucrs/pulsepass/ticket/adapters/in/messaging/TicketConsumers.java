package br.pucrs.pulsepass.ticket.adapters.in.messaging;

import br.pucrs.pulsepass.commons.events.EventEnvelope;
import br.pucrs.pulsepass.commons.events.Topicos;
import br.pucrs.pulsepass.commons.kafka.EnvelopeParser;
import br.pucrs.pulsepass.ticket.application.EmissaoIngressos;
import br.pucrs.pulsepass.ticket.application.ProjecaoENotificacao;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Consumidores do Ticket Service (documento 3, seção 3.9) e o {@code PdfJobWorker}. Grupos
 * separados recebem todas as mensagens sem competir.
 */
@Component
public class TicketConsumers {

  private static final Logger LOG = LoggerFactory.getLogger(TicketConsumers.class);

  private final EnvelopeParser parser;
  private final EmissaoIngressos emissao;
  private final ProjecaoENotificacao projecao;

  public TicketConsumers(
      EnvelopeParser parser, EmissaoIngressos emissao, ProjecaoENotificacao projecao) {
    this.parser = parser;
    this.emissao = emissao;
    this.projecao = projecao;
  }

  /** {@code tkt-emissao}: PagamentoConfirmado → ingressos PENDENTE + jobs (US25). */
  @KafkaListener(topics = Topicos.CHECKOUT_PEDIDOS, groupId = EmissaoIngressos.GRUPO_EMISSAO)
  public void pagamentos(String mensagem) {
    EventEnvelope ev = parser.ler(mensagem);
    if ("PagamentoConfirmado".equals(ev.tipo())) {
      int n = emissao.registrar(ev);
      LOG.info("PagamentoConfirmado {}: {} ingresso(s) registrado(s)", ev.eventId(), n);
    }
  }

  /** {@code tkt-catalogo}: projeção de eventos e operadores vinculados. */
  @KafkaListener(topics = Topicos.INVENTARIO_CATALOGO, groupId = "tkt-catalogo")
  public void catalogo(String mensagem) {
    projecao.aplicarCatalogo(parser.ler(mensagem));
  }

  /** {@code tkt-email}: IngressoEmitido → e-mail com PDF (US27). */
  @KafkaListener(topics = Topicos.INGRESSOS, groupId = "tkt-email")
  public void comprovantes(String mensagem) {
    EventEnvelope ev = parser.ler(mensagem);
    if ("IngressoEmitido".equals(ev.tipo())) {
      projecao.enviarComprovante(ev.uuid("ingressoId"));
    }
  }

  /** {@code PdfJobWorker}: gera PDFs pendentes fora do caminho síncrono do pagamento (RNF12). */
  @Scheduled(fixedDelayString = "${pulsepass.pdf.intervalo-ms:500}")
  public void gerarPdfs() {
    try {
      int n;
      do {
        n = emissao.processarJobs(10);
      } while (n == 10);
    } catch (RuntimeException e) {
      LOG.warn("Falha no PdfJobWorker: {}", e.getMessage());
    }
  }
}
