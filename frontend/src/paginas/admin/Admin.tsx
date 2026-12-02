import { useCallback, useEffect, useState } from 'react';
import { NavLink, Route, Routes } from 'react-router-dom';
import { api, ErroApi } from '../../api/http';
import type { FunilView, Totais } from '../../api/tipos';
import { Alerta } from '../../componentes/Alerta';
import { formatarDataHora, formatarMoeda, formatarPercentual } from '../../lib/formato';
import type { Papel } from '../../lib/papeis';

interface Solicitacao { usuarioId: string; nome?: string; email?: string; razaoSocial: string; documento: string; estado: string; motivo?: string; atualizadoEm: string }
interface Usuario { id: string; nome?: string; email?: string; papeis: Papel[] }
interface Registro { id: number; usuarioId?: string; tipo: string; resultado: string; ip?: string; detalhe?: string; ocorridoEm: string }
interface PainelAdmin {
  negocio: { totais: Totais; funil: FunilView; reservasEmAberto: number; eventos: number; organizadoresAprovados: number; organizadoresBloqueados: number;
    topEventos: { evento: { eventoId: string; nome: string }; totais: Totais }[]; geradoEm: string };
  grafanaUrl: string;
}

function useAcao(recarregar: () => void) {
  const [erro, setErro] = useState<string | null>(null);
  const executar = async (f: () => Promise<unknown>) => {
    try { await f(); setErro(null); recarregar(); } catch (e) { setErro(e instanceof ErroApi ? e.message : 'Falha'); }
  };
  return { erro, executar };
}

/** US06: aprovar/recusar/bloquear organizadores. */
function Organizadores() {
  const [filtro, setFiltro] = useState('SOLICITADO');
  const [lista, setLista] = useState<Solicitacao[]>([]);
  const carregar = useCallback(() => {
    api<Solicitacao[]>(`/admin/organizadores${filtro ? `?estado=${filtro}` : ''}`).then(setLista).catch(() => setLista([]));
  }, [filtro]);
  useEffect(carregar, [carregar]);
  const { erro, executar } = useAcao(carregar);
  const decidir = (s: Solicitacao, decisao: string) => {
    const motivo = decisao === 'APROVAR' ? undefined : window.prompt('Motivo (obrigatório):') ?? undefined;
    if (decisao !== 'APROVAR' && !motivo) return;
    void executar(() => api(`/admin/organizadores/${s.usuarioId}`, { method: 'PATCH', corpo: { decisao, motivo } }));
  };
  return (
    <>
      <select aria-label="Filtrar" value={filtro} onChange={(e) => setFiltro(e.target.value)}>
        <option value="SOLICITADO">Pendentes</option><option value="APROVADO">Aprovados</option>
        <option value="RECUSADO">Recusados</option><option value="BLOQUEADO">Bloqueados</option><option value="">Todos</option>
      </select>
      <Alerta mensagem={erro} />
      <table>
        <thead><tr><th>Usuário</th><th>Razão social</th><th>Documento</th><th>Estado</th><th>Atualizado</th><th /></tr></thead>
        <tbody>
          {lista.map((s) => (
            <tr key={s.usuarioId}>
              <td>{s.nome ?? s.usuarioId.slice(0, 8)}<br /><small>{s.email}</small></td>
              <td>{s.razaoSocial}</td><td>{s.documento}</td>
              <td><span className={`selo ${s.estado}`}>{s.estado}</span>{s.motivo && <><br /><small>{s.motivo}</small></>}</td>
              <td>{formatarDataHora(s.atualizadoEm)}</td>
              <td className="acoes">
                {(s.estado === 'SOLICITADO' || s.estado === 'BLOQUEADO') && <button onClick={() => decidir(s, 'APROVAR')}>Aprovar</button>}
                {s.estado === 'SOLICITADO' && <button className="secundario" onClick={() => decidir(s, 'RECUSAR')}>Recusar</button>}
                {s.estado === 'APROVADO' && <button className="perigo" onClick={() => decidir(s, 'BLOQUEAR')}>Bloquear</button>}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </>
  );
}

/** US07: papéis (organizador muda só pela aprovação). */
function Usuarios() {
  const [busca, setBusca] = useState('');
  const [lista, setLista] = useState<Usuario[]>([]);
  const carregar = useCallback(() => {
    api<Usuario[]>(`/admin/usuarios?busca=${encodeURIComponent(busca)}`).then(setLista).catch(() => setLista([]));
  }, [busca]);
  useEffect(carregar, [carregar]);
  const { erro, executar } = useAcao(carregar);
  const alternar = (u: Usuario, p: Papel) => {
    const papeis = u.papeis.includes(p) ? u.papeis.filter((x) => x !== p) : [...u.papeis, p];
    void executar(() => api(`/admin/usuarios/${u.id}/papeis`, { method: 'PUT', corpo: { papeis } }));
  };
  return (
    <>
      <input aria-label="Buscar usuário" placeholder="Nome ou e-mail" value={busca} onChange={(e) => setBusca(e.target.value)} />
      <Alerta mensagem={erro} />
      <p className="dica">A lista mostra quem já entrou ao menos uma vez. Mudanças valem no próximo refresh do token (≤ 5 min); perdas de papel derrubam os tokens antigos na hora.</p>
      <table>
        <thead><tr><th>Usuário</th><th>Cliente</th><th>Operador</th><th>Admin</th><th>Organizador</th></tr></thead>
        <tbody>
          {lista.map((u) => (
            <tr key={u.id}>
              <td>{u.nome}<br /><small>{u.email}</small></td>
              {(['CLIENTE', 'OPERADOR', 'ADMIN'] as Papel[]).map((p) => (
                <td key={p}><input type="checkbox" aria-label={`${p} de ${u.nome}`} checked={u.papeis.includes(p)} onChange={() => alternar(u, p)} /></td>
              ))}
              <td>{u.papeis.includes('ORGANIZADOR') ? 'sim' : '—'}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </>
  );
}

/** US08: trilha de auditoria (somente leitura). */
function Auditoria() {
  const [tipo, setTipo] = useState('');
  const [pagina, setPagina] = useState(0);
  const [lista, setLista] = useState<Registro[]>([]);
  useEffect(() => {
    api<Registro[]>(`/admin/auditoria?pagina=${pagina}${tipo ? `&tipo=${tipo}` : ''}`).then(setLista).catch(() => setLista([]));
  }, [tipo, pagina]);
  return (
    <>
      <select aria-label="Tipo" value={tipo} onChange={(e) => { setTipo(e.target.value); setPagina(0); }}>
        <option value="">Todos</option>
        {['LOGIN', 'FALHA_LOGIN', 'REFRESH', 'LOGOUT', 'REVOGACAO', 'PAPEL', 'APROVACAO', 'SOLICITACAO_ORGANIZADOR'].map((t) => <option key={t}>{t}</option>)}
      </select>
      <table>
        <thead><tr><th>Quando</th><th>Tipo</th><th>Resultado</th><th>Usuário</th><th>IP</th><th>Detalhe</th></tr></thead>
        <tbody>
          {lista.map((r) => (
            <tr key={r.id}><td>{formatarDataHora(r.ocorridoEm)}</td><td>{r.tipo}</td><td>{r.resultado}</td>
              <td><small>{r.usuarioId?.slice(0, 8)}</small></td><td>{r.ip}</td><td>{r.detalhe}</td></tr>
          ))}
        </tbody>
      </table>
      <div className="acoes">
        <button className="secundario" disabled={pagina === 0} onClick={() => setPagina(pagina - 1)}>Anterior</button>
        <button className="secundario" disabled={lista.length < 50} onClick={() => setPagina(pagina + 1)}>Próxima</button>
      </div>
    </>
  );
}

/** US35: painel da plataforma (negócio aqui; técnico no Grafana). */
function Telemetria() {
  const [p, setP] = useState<PainelAdmin | null>(null);
  useEffect(() => {
    const carregar = () => api<PainelAdmin>('/admin/painel').then(setP).catch(() => undefined);
    void carregar();
    const t = setInterval(carregar, 10000);
    return () => clearInterval(t);
  }, []);
  if (!p) return <p className="carregando">Carregando…</p>;
  const n = p.negocio;
  return (
    <>
      <div className="kpis">
        <div><span>Receita total</span><strong>{formatarMoeda(n.totais.receitaCentavos)}</strong></div>
        <div><span>Ingressos</span><strong>{n.totais.ingressos}</strong></div>
        <div><span>Reservas em aberto</span><strong>{n.reservasEmAberto}</strong></div>
        <div><span>Reservas expiradas</span><strong>{n.totais.expirados}</strong></div>
        <div><span>Conversão</span><strong>{formatarPercentual(n.funil.conversao)}</strong></div>
        <div><span>Eventos</span><strong>{n.eventos}</strong></div>
      </div>
      <p>Requisições/s, latência p95, erros e <i>consumer lag</i> do Kafka: <a href={p.grafanaUrl} target="_blank" rel="noreferrer">abrir Grafana</a>.</p>
      <h2>Eventos com maior receita</h2>
      <table>
        <thead><tr><th>Evento</th><th>Pagos</th><th>Receita</th></tr></thead>
        <tbody>{n.topEventos.map((t) => <tr key={t.evento.eventoId}><td>{t.evento.nome}</td><td>{t.totais.pagos}</td><td>{formatarMoeda(t.totais.receitaCentavos)}</td></tr>)}</tbody>
      </table>
      <p className="dica">Atualizado em {formatarDataHora(n.geradoEm)}</p>
    </>
  );
}

export function Admin() {
  return (
    <section>
      <h1>Administração</h1>
      <nav className="abas">
        <NavLink to="/admin" end>Organizadores</NavLink>
        <NavLink to="/admin/usuarios">Usuários e papéis</NavLink>
        <NavLink to="/admin/auditoria">Auditoria</NavLink>
        <NavLink to="/admin/telemetria">Telemetria</NavLink>
      </nav>
      <Routes>
        <Route index element={<Organizadores />} />
        <Route path="usuarios" element={<Usuarios />} />
        <Route path="auditoria" element={<Auditoria />} />
        <Route path="telemetria" element={<Telemetria />} />
      </Routes>
    </section>
  );
}
