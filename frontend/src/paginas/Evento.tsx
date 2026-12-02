import { useCallback, useEffect, useMemo, useState } from 'react';
import { useNavigate, useParams } from 'react-router-dom';
import { api, ErroApi } from '../api/http';
import type { EventoDetalhe, Pedido, Setor } from '../api/tipos';
import { useAuth } from '../auth/AuthContext';
import { Alerta } from '../componentes/Alerta';
import { alternarSelecao, aplicarMudanca, porFileira, selecaoValida, type Assento, type MudancaAssentos } from '../lib/assentos';
import { formatarDataHora, formatarMoeda } from '../lib/formato';
import { ChavesPorIntencao } from '../lib/idempotencia';
import { temPapel } from '../lib/papeis';
import { telemetria } from '../lib/telemetria';
import { useAssinatura } from '../tempo-real/stomp';

const chaves = new ChavesPorIntencao();

/** US15 detalhe, US17 mapa, US18 reserva atômica, US20 disponibilidade em tempo real. */
export function Evento() {
  const { id = '' } = useParams();
  const navegar = useNavigate();
  const { usuario, entrar } = useAuth();
  const [evento, setEvento] = useState<EventoDetalhe | null>(null);
  const [setorId, setSetorId] = useState<string | null>(null);
  const [mapa, setMapa] = useState<Assento[]>([]);
  const [selecao, setSelecao] = useState<string[]>([]);
  const [erro, setErro] = useState<string | null>(null);
  const [enviando, setEnviando] = useState(false);

  useEffect(() => {
    api<EventoDetalhe>(`/eventos/${id}`, { publico: true })
      .then((e) => {
        setEvento(e);
        setSetorId(e.setores[0]?.id ?? null);
        telemetria.registrar({ tipo: 'EventoVisualizado', eventoId: e.id });
      })
      .catch((e) => setErro(e instanceof ErroApi ? e.message : 'Evento não encontrado'));
  }, [id]);

  const carregarMapa = useCallback(() => {
    if (!setorId) return;
    api<Assento[]>(`/eventos/${id}/setores/${setorId}/assentos`, { publico: true })
      .then((m) => {
        setMapa(m);
        setSelecao((s) => selecaoValida(s, m));
      })
      .catch(() => setErro('Falha ao carregar o mapa'));
  }, [id, setorId]);

  useEffect(carregarMapa, [carregarMapa]);

  useAssinatura<MudancaAssentos>(
    evento ? `/topic/eventos/${evento.id}/assentos` : null,
    (m) => setMapa((atual) => {
      const novo = aplicarMudanca(atual, m);
      setSelecao((s) => selecaoValida(s, novo));
      return novo;
    }),
    carregarMapa,
  );

  const setor: Setor | undefined = evento?.setores.find((s) => s.id === setorId);
  const loteAtivo = setor?.lotes.find((l) => l.ativo);
  const total = (loteAtivo?.precoCentavos ?? 0) * selecao.length;
  const fileiras = useMemo(() => porFileira(mapa), [mapa]);

  const reservar = async () => {
    if (!usuario) return entrar(`/eventos/${id}`);
    setEnviando(true);
    setErro(null);
    const intencao = `reservar:${id}:${[...selecao].sort().join(',')}`;
    try {
      telemetria.registrar({ tipo: 'CheckoutIniciado', eventoId: id });
      const p = await api<Pedido>('/pedidos', {
        method: 'POST',
        corpo: { eventoId: id, assentos: selecao },
        idempotencyKey: chaves.obter(intencao),
      });
      chaves.concluir(intencao);
      navegar(`/pedidos/${p.id}`);
    } catch (e) {
      if (e instanceof ErroApi && e.status < 500) chaves.concluir(intencao);
      setErro(e instanceof ErroApi ? e.message : 'Falha ao reservar');
      carregarMapa();
    } finally {
      setEnviando(false);
    }
  };

  if (!evento) return <><Alerta mensagem={erro} />{!erro && <p className="carregando">Carregando…</p>}</>;
  const podeComprar = !usuario || temPapel(usuario, 'CLIENTE');

  return (
    <section>
      <h1>{evento.nome}</h1>
      <p>{formatarDataHora(evento.inicio)} · {evento.localNome} · {evento.cidade}</p>
      {evento.descricao && <p>{evento.descricao}</p>}
      <div className="abas" role="tablist">
        {evento.setores.map((s) => (
          <button key={s.id} role="tab" aria-selected={s.id === setorId} className={s.id === setorId ? 'ativa' : ''}
            onClick={() => { setSetorId(s.id); setSelecao([]); }}>
            {s.nome} <small>({s.disponiveis} livres)</small>
          </button>
        ))}
      </div>
      {setor && (
        <p>Lote atual: {loteAtivo ? `${loteAtivo.nome} · ${formatarMoeda(loteAtivo.precoCentavos)}` : 'nenhum lote à venda agora'}</p>
      )}
      <div className="legenda">
        <span className="assento DISPONIVEL" /> livre <span className="assento selecionado" /> seu
        <span className="assento RESERVADO" /> reservado <span className="assento VENDIDO" /> vendido
      </div>
      <div className="mapa" aria-label="Mapa de assentos">
        <div className="palco">PALCO</div>
        {[...fileiras.entries()].map(([f, lista]) => (
          <div key={f} className="fileira">
            {lista.map((a) => {
              const sel = selecao.includes(a.id);
              return (
                <button key={a.id} className={`assento ${sel ? 'selecionado' : a.estado}`}
                  disabled={a.estado !== 'DISPONIVEL' || !podeComprar}
                  aria-pressed={sel} title={`${a.rotulo} (${a.estado.toLowerCase()})`}
                  onClick={() => setSelecao((s) => alternarSelecao(s, a.id))}>
                  {a.rotulo}
                </button>
              );
            })}
          </div>
        ))}
      </div>
      <Alerta mensagem={erro} />
      <div className="resumo">
        <span>{selecao.length} assento(s) · {formatarMoeda(total)}</span>
        <button disabled={selecao.length === 0 || enviando || !loteAtivo || !podeComprar} onClick={() => void reservar()}>
          {usuario ? (enviando ? 'Reservando…' : 'Reservar por 10 minutos') : 'Entrar para comprar'}
        </button>
      </div>
      {selecao.length >= 6 && <p className="dica">Máximo de 6 assentos por pedido.</p>}
    </section>
  );
}
