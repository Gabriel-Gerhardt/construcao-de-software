import { useEffect, useRef, useState } from 'react';
import { api, ErroApi } from '../../api/http';
import { Alerta } from '../../componentes/Alerta';
import { formatarDataHora } from '../../lib/formato';

interface EventoOp { eventoId: string; nome: string; inicio?: string }
interface Resposta { resultado: 'LIBERADO' | 'JA_UTILIZADO' | 'INVALIDO' | 'NAO_AUTORIZADO'; setorAssento?: string; titular?: string; utilizadoEm?: string }

const COR = { LIBERADO: 'verde', JA_UTILIZADO: 'amarelo', INVALIDO: 'vermelho', NAO_AUTORIZADO: 'vermelho' } as const;
const TEXTO = { LIBERADO: 'Acesso liberado', JA_UTILIZADO: 'Ingresso já utilizado', INVALIDO: 'Ingresso inválido', NAO_AUTORIZADO: 'Você não está vinculado a este evento' } as const;

/** US29 validar QR (leitor USB/câmera digita o texto do QR + Enter) e US30 consulta por código. */
export function Portaria() {
  const [eventos, setEventos] = useState<EventoOp[]>([]);
  const [eventoId, setEventoId] = useState('');
  const [qr, setQr] = useState('');
  const [codigo, setCodigo] = useState('');
  const [resp, setResp] = useState<Resposta | null>(null);
  const [consulta, setConsulta] = useState<Record<string, string> | null>(null);
  const [erro, setErro] = useState<string | null>(null);
  const campo = useRef<HTMLInputElement>(null);

  useEffect(() => {
    api<EventoOp[]>('/operador/eventos').then((e) => { setEventos(e); setEventoId(e[0]?.eventoId ?? ''); }).catch(() => setEventos([]));
  }, []);

  const validar = async () => {
    setErro(null);
    try {
      setResp(await api<Resposta>('/validacoes', { method: 'POST', corpo: { eventoId, qr } }));
    } catch (e) {
      if (e instanceof ErroApi && e.status === 403) setResp({ resultado: 'NAO_AUTORIZADO' });
      else setErro(e instanceof ErroApi ? e.message : 'Falha na validação');
    }
    setQr('');
    campo.current?.focus();
  };

  const consultar = async () => {
    try {
      setConsulta(await api<Record<string, string>>(`/operador/ingressos?codigo=${encodeURIComponent(codigo)}`));
      setErro(null);
    } catch (e) {
      setConsulta(null);
      setErro(e instanceof ErroApi ? e.message : 'Não encontrado');
    }
  };

  return (
    <section className="portaria">
      <h1>Portaria</h1>
      {eventos.length === 0 ? <p>Você ainda não foi vinculado a nenhum evento.</p> : (
        <label>Evento
          <select value={eventoId} onChange={(e) => setEventoId(e.target.value)}>
            {eventos.map((e) => <option key={e.eventoId} value={e.eventoId}>{e.nome} · {formatarDataHora(e.inicio)}</option>)}
          </select>
        </label>
      )}
      <form onSubmit={(e) => { e.preventDefault(); void validar(); }}>
        <label>QR Code (aponte o leitor)
          <input ref={campo} autoFocus value={qr} onChange={(e) => setQr(e.target.value)} placeholder="PP1.…" />
        </label>
        <button type="submit" disabled={!qr || !eventoId}>Validar</button>
      </form>
      {resp && (
        <div className={`resultado ${COR[resp.resultado]}`} role="status">
          <strong>{TEXTO[resp.resultado]}</strong>
          {resp.setorAssento && <p>{resp.setorAssento} · {resp.titular}</p>}
          {resp.resultado === 'JA_UTILIZADO' && resp.utilizadoEm && <p>em {formatarDataHora(resp.utilizadoEm)}</p>}
        </div>
      )}
      <Alerta mensagem={erro} />
      <h2>Consultar por código</h2>
      <form onSubmit={(e) => { e.preventDefault(); void consultar(); }} className="filtros">
        <input aria-label="Código" value={codigo} onChange={(e) => setCodigo(e.target.value)} placeholder="10 caracteres" />
        <button type="submit" disabled={!codigo}>Consultar</button>
      </form>
      {consulta && (
        <dl className="detalhes">
          <dt>Evento</dt><dd>{consulta.eventoNome}</dd>
          <dt>Lugar</dt><dd>{consulta.setorAssento}</dd>
          <dt>Titular</dt><dd>{consulta.titular}</dd>
          <dt>Estado</dt><dd>{consulta.estado}</dd>
          {consulta.utilizadoEm && <><dt>Utilizado em</dt><dd>{formatarDataHora(consulta.utilizadoEm)}</dd></>}
        </dl>
      )}
    </section>
  );
}
