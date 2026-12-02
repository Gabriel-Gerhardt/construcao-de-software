package br.pucrs.pulsepass.inventory.application;

import br.pucrs.pulsepass.commons.web.ApiException;
import br.pucrs.pulsepass.inventory.application.Visoes.AssentoView;
import br.pucrs.pulsepass.inventory.application.Visoes.EventoDetalhe;
import br.pucrs.pulsepass.inventory.application.Visoes.EventoResumo;
import br.pucrs.pulsepass.inventory.application.port.CatalogoCache;
import br.pucrs.pulsepass.inventory.application.port.InventarioRepositorio;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.stereotype.Service;

/** Catálogo de alta leitura com cache-aside (EP4, RNF09). */
@Service
public class ConsultarCatalogo {

  static final String PREFIXO_CATALOGO = "inv:catalogo:";
  static final String PREFIXO_MAPA = "inv:mapa:";
  private static final Duration TTL_CATALOGO = Duration.ofSeconds(30);
  private static final Duration TTL_MAPA = Duration.ofSeconds(2);

  private final InventarioRepositorio repo;
  private final CatalogoCache cache;
  private final Clock clock;

  public ConsultarCatalogo(InventarioRepositorio repo, CatalogoCache cache, Clock clock) {
    this.repo = repo;
    this.cache = cache;
    this.clock = clock;
  }

  /** Lista eventos publicados, com busca por nome e filtro por cidade (US14, US16). */
  public List<EventoResumo> listar(String termo, String cidade) {
    String t = normalizar(termo);
    String c = normalizar(cidade);
    String chave = PREFIXO_CATALOGO + "lista:" + t + ":" + c;
    EventoResumo[] r =
        cache.obter(
            chave,
            TTL_CATALOGO,
            EventoResumo[].class,
            () -> repo.catalogo(t, c, Instant.now(clock)).toArray(EventoResumo[]::new));
    return Arrays.asList(r);
  }

  /** Detalhe de evento publicado (US15). Rascunhos não aparecem para o público. */
  public EventoDetalhe detalhe(UUID eventoId) {
    String chave = PREFIXO_CATALOGO + "evento:" + eventoId;
    EventoDetalhe d =
        cache.obter(
            chave,
            TTL_CATALOGO,
            EventoDetalhe.class,
            () -> repo.detalhe(eventoId, Instant.now(clock)).orElse(null));
    if (d == null || "RASCUNHO".equals(d.estado())) {
      throw ApiException.naoEncontrado("Evento");
    }
    return d;
  }

  /** Mapa de assentos do setor (US17). TTL curto: a mudança chega por WebSocket (US20). */
  public List<AssentoView> mapa(UUID eventoId, UUID setorId) {
    repo.setor(setorId)
        .filter(s -> s.eventoId().equals(eventoId))
        .orElseThrow(() -> ApiException.naoEncontrado("Setor"));
    AssentoView[] r =
        cache.obter(
            PREFIXO_MAPA + setorId,
            TTL_MAPA,
            AssentoView[].class,
            () -> repo.assentos(setorId).toArray(AssentoView[]::new));
    return Arrays.asList(r);
  }

  static String normalizar(String s) {
    return s == null ? "" : s.strip().toLowerCase(Locale.ROOT);
  }
}
