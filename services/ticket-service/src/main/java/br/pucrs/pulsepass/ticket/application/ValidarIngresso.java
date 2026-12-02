package br.pucrs.pulsepass.ticket.application;

import br.pucrs.pulsepass.commons.events.DomainEvent;
import br.pucrs.pulsepass.commons.events.Topicos;
import br.pucrs.pulsepass.commons.events.UuidV7;
import br.pucrs.pulsepass.commons.outbox.OutboxWriter;
import br.pucrs.pulsepass.ticket.application.port.Portas.Ingresso;
import br.pucrs.pulsepass.ticket.application.port.Portas.IngressoRepositorio;
import br.pucrs.pulsepass.ticket.domain.AssinadorEd25519;
import br.pucrs.pulsepass.ticket.domain.QrIngresso;
import br.pucrs.pulsepass.ticket.domain.Validacao;
import br.pucrs.pulsepass.ticket.domain.Validacao.EstadoIngresso;
import br.pucrs.pulsepass.ticket.domain.Validacao.Resultado;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Check-in na portaria: assinatura + vínculo do operador + uso único atômico (US29, RNF22). */
@Service
public class ValidarIngresso {

  /** Resposta ao operador. */
  public record Resposta(
      Resultado resultado,
      UUID ingressoId,
      String setorAssento,
      String titular,
      Instant utilizadoEm) {}

  private final IngressoRepositorio repo;
  private final AssinadorEd25519 assinador;
  private final OutboxWriter outbox;
  private final Clock clock;
  private final MeterRegistry metricas;

  public ValidarIngresso(
      IngressoRepositorio repo,
      AssinadorEd25519 assinador,
      OutboxWriter outbox,
      Clock clock,
      MeterRegistry metricas) {
    this.repo = repo;
    this.assinador = assinador;
    this.outbox = outbox;
    this.clock = clock;
    this.metricas = metricas;
  }

  @Transactional
  public Resposta validar(UUID operadorId, UUID eventoSelecionado, String textoQr) {
    QrIngresso qr;
    try {
      qr = QrIngresso.ler(textoQr);
    } catch (IllegalArgumentException e) {
      return registrar(operadorId, null, eventoSelecionado, Resultado.INVALIDO, null);
    }
    boolean assinaturaOk = assinador.verificar(qr);
    Optional<Ingresso> ingresso = assinaturaOk ? repo.buscar(qr.ingressoId()) : Optional.empty();
    // O QR assinado tem que corresponder ao ingresso emitido (mesmo carimbo de tempo).
    boolean confere =
        ingresso
            .map(i -> qr.eventoId().equals(i.eventoId()) && qr.conteudo().equals(i.qr()))
            .orElse(false);
    // O vínculo é verificado no evento que o operador está validando (ou no do QR, se ausente);
    // ingresso de outro evento vira INVALIDO (vermelho), não 403.
    UUID eventoDoOperador = eventoSelecionado != null ? eventoSelecionado : qr.eventoId();
    boolean vinculado = repo.operadorVinculado(eventoDoOperador, operadorId);
    Resultado pre =
        Validacao.preChecar(
            assinaturaOk && confere,
            qr.eventoId(),
            eventoSelecionado,
            vinculado,
            ingresso.map(Ingresso::estado).orElse(null));
    if (pre != null) {
      return registrar(operadorId, ingresso.orElse(null), qr.eventoId(), pre, null);
    }
    Instant agora = Instant.now(clock);
    if (!repo.marcarUtilizado(qr.ingressoId(), agora)) {
      // Outra leitura simultânea venceu: só uma passa (I9).
      Ingresso atual = repo.buscar(qr.ingressoId()).orElseThrow();
      return registrar(
          operadorId,
          atual,
          qr.eventoId(),
          atual.estado() == EstadoIngresso.UTILIZADO ? Resultado.JA_UTILIZADO : Resultado.INVALIDO,
          null);
    }
    Ingresso i = ingresso.get();
    outbox.gravar(
        new DomainEvent(
            Topicos.INGRESSOS,
            i.id().toString(),
            "IngressoUtilizado",
            i.id(),
            3,
            i.pedidoId(),
            Map.of(
                "ingressoId",
                i.id().toString(),
                "eventoId",
                i.eventoId().toString(),
                "operadorId",
                operadorId.toString(),
                "utilizadoEm",
                agora.toString())));
    return registrar(operadorId, i, i.eventoId(), Resultado.LIBERADO, agora);
  }

  private Resposta registrar(
      UUID operador, Ingresso i, UUID eventoId, Resultado r, Instant usadoAgora) {
    repo.registrarValidacao(UuidV7.gerar(clock), i == null ? null : i.id(), eventoId, operador, r);
    metricas.counter("validacoes_total", "resultado", r.name()).increment();
    if (i == null) {
      return new Resposta(r, null, null, null, null);
    }
    return new Resposta(
        r,
        i.id(),
        i.setorAssento(),
        i.titularNome(),
        usadoAgora != null ? usadoAgora : i.utilizadoEm());
  }
}
