import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { api, ErroApi } from '../api/http';
import type { EventoResumo } from '../api/tipos';
import { Alerta } from '../componentes/Alerta';
import { formatarDataHora, formatarMoeda } from '../lib/formato';

/** US14 listar eventos e US16 busca/filtros (cache Redis no Inventário). */
export function Catalogo() {
  const [eventos, setEventos] = useState<EventoResumo[] | null>(null);
  const [q, setQ] = useState('');
  const [cidade, setCidade] = useState('');
  const [erro, setErro] = useState<string | null>(null);

  const buscar = async (termo = q, c = cidade) => {
    const p = new URLSearchParams();
    if (termo) p.set('q', termo);
    if (c) p.set('cidade', c);
    try {
      setEventos(await api<EventoResumo[]>(`/eventos?${p}`, { publico: true }));
      setErro(null);
    } catch (e) {
      setErro(e instanceof ErroApi ? e.message : 'Falha ao carregar eventos');
    }
  };

  useEffect(() => {
    void buscar('', '');
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  return (
    <section>
      <h1>Eventos</h1>
      <form className="filtros" onSubmit={(e) => { e.preventDefault(); void buscar(); }}>
        <input aria-label="Buscar" placeholder="Artista, festival…" value={q} onChange={(e) => setQ(e.target.value)} />
        <input aria-label="Cidade" placeholder="Cidade" value={cidade} onChange={(e) => setCidade(e.target.value)} />
        <button type="submit">Buscar</button>
      </form>
      <Alerta mensagem={erro} />
      {eventos === null ? <p className="carregando">Carregando…</p> : eventos.length === 0 ? (
        <p>Nenhum evento encontrado.</p>
      ) : (
        <ul className="grade-eventos">
          {eventos.map((e) => (
            <li key={e.id} className="cartao">
              {e.imagemUrl ? <img src={e.imagemUrl} alt="" loading="lazy" /> : <div className="capa" aria-hidden />}
              <h2><Link to={`/eventos/${e.id}`}>{e.nome}</Link></h2>
              <p>{formatarDataHora(e.inicio)} · {e.localNome ? `${e.localNome}, ` : ''}{e.cidade}</p>
              <p className="preco">
                {e.esgotado ? <span className="selo vermelho">Esgotado</span> : <>A partir de {formatarMoeda(e.menorPrecoCentavos)}</>}
              </p>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
