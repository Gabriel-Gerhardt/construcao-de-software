package br.pucrs.pulsepass.ticket.application.port;

import br.pucrs.pulsepass.ticket.domain.Validacao.EstadoIngresso;
import br.pucrs.pulsepass.ticket.domain.Validacao.Resultado;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Portas de saída do Ticket Service. */
public final class Portas {

  private Portas() {}

  /** Ingresso como lido do banco. */
  public record Ingresso(
      UUID id,
      UUID itemPedidoId,
      UUID pedidoId,
      UUID eventoId,
      UUID titularId,
      String titularNome,
      String titularEmail,
      String setorAssento,
      String codigo,
      EstadoIngresso estado,
      Instant emitidoEm,
      Instant utilizadoEm,
      String qr,
      String caminhoPdf) {}

  /** Novo ingresso PENDENTE. */
  public record NovoIngresso(
      UUID id,
      UUID itemPedidoId,
      UUID pedidoId,
      UUID eventoId,
      UUID titularId,
      String titularNome,
      String titularEmail,
      String setorAssento,
      String codigo) {}

  /** Projeção de evento recebida do Inventário. */
  public record EventoProjecao(
      UUID eventoId,
      UUID organizadorId,
      String nome,
      Instant inicio,
      String localNome,
      String cidade,
      String estado) {}

  /** Job de PDF pendente. */
  public record JobPdf(UUID ingressoId, int tentativas) {}

  /** Persistência. */
  public interface IngressoRepositorio {

    /** Insere ingresso + job; {@code false} se já existia (UNIQUE item_pedido_id). */
    boolean inserirComJob(NovoIngresso i);

    Optional<Ingresso> buscar(UUID id);

    Optional<Ingresso> buscarPorCodigo(String codigo);

    List<Ingresso> doTitular(UUID titularId);

    List<JobPdf> travarJobsPendentes(int limite);

    void marcarEmitido(UUID id, Instant emitidoEm, String qr, String caminhoPdf);

    void registrarFalhaJob(UUID id, String erro, int maxTentativas);

    /** {@code UPDATE ... SET estado='UTILIZADO' WHERE id=? AND estado='EMITIDO'} (I9). */
    boolean marcarUtilizado(UUID id, Instant quando);

    void registrarValidacao(
        UUID id, UUID ingressoId, UUID eventoId, UUID operadorId, Resultado resultado);

    void salvarEvento(EventoProjecao e);

    Optional<EventoProjecao> evento(UUID eventoId);

    void substituirOperadores(UUID eventoId, List<UUID> operadores);

    boolean operadorVinculado(UUID eventoId, UUID operadorId);

    List<EventoProjecao> eventosDoOperador(UUID operadorId);

    /** Registra notificação PENDENTE; devolve o estado atual (PENDENTE/ENVIADA/FALHOU). */
    String prepararNotificacao(UUID id, UUID ingressoId, String canal, String messageId);

    void concluirNotificacao(UUID ingressoId, String canal, boolean enviada);
  }

  /** Armazenamento dos PDFs (volume). */
  public interface ArmazenamentoPdf {

    /** Grava em arquivo temporário e renomeia de forma atômica; devolve o caminho relativo. */
    String gravar(UUID ingressoId, byte[] pdf);

    byte[] ler(String caminho);
  }

  /** Geração do PDF do ingresso. */
  public interface GeradorPdf {

    /** Dados impressos no ingresso. */
    record DadosIngresso(
        UUID ingressoId,
        String codigo,
        String eventoNome,
        Instant eventoInicio,
        String local,
        String setorAssento,
        String titular,
        Instant emitidoEm,
        String qr) {}

    byte[] gerar(DadosIngresso dados);
  }

  /**
   * Canal de notificação (US27, disparo multicanal). Implementações atuais: e-mail (SMTP) e tela
   * (Realtime via WebSocket, que consome {@code ingressos.v1}). SMS e push entram como novos
   * adaptadores sem mudar o caso de uso.
   */
  public interface CanalNotificacao {

    String nome();

    void enviar(Ingresso ingresso, String eventoNome, byte[] pdf, String messageId);
  }
}
