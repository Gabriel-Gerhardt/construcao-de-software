import { useCallback, useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { api, ErroApi } from '../../api/http';
import type { EventoDetalhe } from '../../api/tipos';
import { Alerta } from '../../componentes/Alerta';
import { formatarDataHora, formatarMoeda, reaisParaCentavos } from '../../lib/formato';

interface Operador { id: string; nome: string; email?: string }

/** US10 lotes, US11 mapa por setor, US12 publicar/encerrar, US13 encerrar lote, vínculo de operadores (US29). */
export function GerirEvento() {
  const { id = '' } = useParams();
  const [ev, setEv] = useState<EventoDetalhe | null>(null);
  const [erro, setErro] = useState<string | null>(null);
  const [ok, setOk] = useState<string | null>(null);
  const [setor, setSetor] = useState({ nome: '', tipo: 'NUMERADO', fileiras: 5, assentosPorFileira: 10, capacidade: 0 });
  const [lote, setLote] = useState({ setorId: '', nome: '1º lote', preco: '', quantidade: 50, vendeDe: '', vendeAte: '' });
  const [operadores, setOperadores] = useState<Operador[]>([]);
  const [vinculados, setVinculados] = useState<string[]>([]);

  const carregar = useCallback(() => {
    api<EventoDetalhe>(`/organizador/eventos/${id}`).then((e) => {
      setEv(e);
      setVinculados(e.operadores.map((o) => o.id));
      setLote((l) => ({ ...l, setorId: l.setorId || e.setores[0]?.id || '' }));
    }).catch((e) => setErro(e instanceof ErroApi ? e.message : 'Evento não encontrado'));
  }, [id]);
  useEffect(carregar, [carregar]);
  useEffect(() => {
    api<Operador[]>('/organizador/operadores').then(setOperadores).catch(() => setOperadores([]));
  }, []);

  const acao = async (f: () => Promise<unknown>, sucesso: string) => {
    setErro(null);
    try {
      await f();
      setOk(sucesso);
      carregar();
    } catch (e) {
      setOk(null);
      setErro(e instanceof ErroApi ? e.message : 'Falha na operação');
    }
  };

  if (!ev) return <><Alerta mensagem={erro} />{!erro && <p className="carregando">Carregando…</p>}</>;
  const editavel = ev.estado === 'RASCUNHO' || ev.estado === 'PUBLICADO';

  return (
    <section>
      <div className="cabecalho">
        <h1>{ev.nome} <span className={`selo ${ev.estado}`}>{ev.estado}</span></h1>
        <div className="acoes">
          {ev.estado === 'RASCUNHO' && <button onClick={() => void acao(() => api(`/organizador/eventos/${id}/publicacao`, { method: 'POST' }), 'Evento publicado')}>Publicar</button>}
          {ev.estado === 'PUBLICADO' && <button className="perigo" onClick={() => void acao(() => api(`/organizador/eventos/${id}/encerramento`, { method: 'POST' }), 'Vendas encerradas')}>Encerrar vendas</button>}
          {ev.estado !== 'RASCUNHO' && <Link className="botao secundario" to={`/organizador/eventos/${id}/painel`}>Painel de vendas</Link>}
        </div>
      </div>
      <p>{formatarDataHora(ev.inicio)} · {ev.localNome} · {ev.cidade}</p>
      <Alerta mensagem={erro} />
      <Alerta mensagem={ok} tipo="ok" />

      <h2>Setores e lotes</h2>
      {ev.setores.map((s) => (
        <div key={s.id} className="cartao">
          <h3>{s.nome} <small>{s.tipo === 'NUMERADO' ? `${s.fileiras} × ${s.assentosPorFileira}` : 'pista'} · {s.capacidade} lugares · {s.disponiveis} livres</small></h3>
          <table>
            <thead><tr><th>Lote</th><th>Preço</th><th>Qtd.</th><th>Vendidos</th><th>Janela</th><th>Situação</th><th /></tr></thead>
            <tbody>
              {s.lotes.map((l) => (
                <tr key={l.id}>
                  <td>{l.nome}</td><td>{formatarMoeda(l.precoCentavos)}</td><td>{l.quantidade}</td><td>{l.vendidos}</td>
                  <td>{formatarDataHora(l.vendeDe)} – {formatarDataHora(l.vendeAte)}</td>
                  <td>{l.encerrado ? 'encerrado' : l.ativo ? 'à venda' : 'fora da janela'}</td>
                  <td>{!l.encerrado && <button className="secundario" onClick={() => void acao(() => api(`/organizador/eventos/${id}/lotes/${l.id}/encerramento`, { method: 'POST' }), 'Lote encerrado')}>Encerrar</button>}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      ))}

      {editavel && (
        <div className="duas-colunas">
          <form className="formulario" onSubmit={(e) => { e.preventDefault(); void acao(() => api(`/organizador/eventos/${id}/setores`, { method: 'POST', corpo: setor }), 'Setor criado'); }}>
            <h3>Novo setor</h3>
            <label>Nome<input required value={setor.nome} onChange={(e) => setSetor({ ...setor, nome: e.target.value })} /></label>
            <label>Tipo
              <select value={setor.tipo} onChange={(e) => setSetor({ ...setor, tipo: e.target.value })}>
                <option value="NUMERADO">Numerado (mapa)</option><option value="PISTA">Pista (sem lugar marcado)</option>
              </select>
            </label>
            {setor.tipo === 'NUMERADO' ? (
              <>
                <label>Fileiras (até 26)<input type="number" min={1} max={26} value={setor.fileiras} onChange={(e) => setSetor({ ...setor, fileiras: +e.target.value })} /></label>
                <label>Assentos por fileira<input type="number" min={1} value={setor.assentosPorFileira} onChange={(e) => setSetor({ ...setor, assentosPorFileira: +e.target.value })} /></label>
              </>
            ) : (
              <label>Capacidade<input type="number" min={1} value={setor.capacidade} onChange={(e) => setSetor({ ...setor, capacidade: +e.target.value })} /></label>
            )}
            <button type="submit">Adicionar setor</button>
          </form>

          <form className="formulario" onSubmit={(e) => {
            e.preventDefault();
            const preco = reaisParaCentavos(lote.preco);
            if (preco == null) { setErro('Preço inválido'); return; }
            void acao(() => api(`/organizador/eventos/${id}/lotes`, { method: 'POST', corpo: {
              setorId: lote.setorId, nome: lote.nome, precoCentavos: preco, quantidade: lote.quantidade,
              vendeDe: new Date(lote.vendeDe).toISOString(), vendeAte: new Date(lote.vendeAte).toISOString(),
            } }), 'Lote criado');
          }}>
            <h3>Novo lote</h3>
            <label>Setor
              <select required value={lote.setorId} onChange={(e) => setLote({ ...lote, setorId: e.target.value })}>
                {ev.setores.map((s) => <option key={s.id} value={s.id}>{s.nome}</option>)}
              </select>
            </label>
            <label>Nome<input required value={lote.nome} onChange={(e) => setLote({ ...lote, nome: e.target.value })} /></label>
            <label>Preço (R$)<input required inputMode="decimal" value={lote.preco} onChange={(e) => setLote({ ...lote, preco: e.target.value })} /></label>
            <label>Quantidade<input type="number" min={1} value={lote.quantidade} onChange={(e) => setLote({ ...lote, quantidade: +e.target.value })} /></label>
            <label>Vende de<input type="datetime-local" required value={lote.vendeDe} onChange={(e) => setLote({ ...lote, vendeDe: e.target.value })} /></label>
            <label>Vende até<input type="datetime-local" required value={lote.vendeAte} onChange={(e) => setLote({ ...lote, vendeAte: e.target.value })} /></label>
            <button type="submit" disabled={ev.setores.length === 0}>Adicionar lote</button>
          </form>
        </div>
      )}

      <h2>Operadores da portaria</h2>
      {operadores.length === 0 ? <p>Nenhum usuário com papel operador. Peça ao admin para conceder o papel.</p> : (
        <form onSubmit={(e) => {
          e.preventDefault();
          const lista = operadores.filter((o) => vinculados.includes(o.id)).map((o) => ({ id: o.id, nome: o.nome }));
          void acao(() => api(`/organizador/eventos/${id}/operadores`, { method: 'PUT', corpo: { operadores: lista } }), 'Operadores atualizados');
        }}>
          {operadores.map((o) => (
            <label key={o.id} className="check">
              <input type="checkbox" checked={vinculados.includes(o.id)}
                onChange={(e) => setVinculados((v) => e.target.checked ? [...v, o.id] : v.filter((x) => x !== o.id))} />
              {o.nome} {o.email && <small>({o.email})</small>}
            </label>
          ))}
          <button type="submit">Salvar operadores</button>
        </form>
      )}
    </section>
  );
}
