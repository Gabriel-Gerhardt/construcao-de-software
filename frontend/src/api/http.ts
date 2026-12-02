/**
 * Cliente HTTP da SPA. O access token fica só em memória; o refresh é feito pelo BFF (IAM) com o
 * cookie HttpOnly (ADR-004). Em 401 renova uma única vez (single-flight) e repete a chamada.
 */
import { mensagemDeErro } from '../lib/erros';
import type { Usuario } from '../lib/papeis';

export class ErroApi extends Error {
  constructor(
    public readonly status: number,
    public readonly codigo: string | undefined,
    mensagem: string,
  ) {
    super(mensagem);
  }
}

export interface Sessao {
  accessToken: string;
  expiraEm: string;
  usuario: Usuario;
}

let sessao: Sessao | null = null;
let renovacao: Promise<Sessao | null> | null = null;
const ouvintes = new Set<(s: Sessao | null) => void>();

export function sessaoAtual(): Sessao | null {
  return sessao;
}

export function aoMudarSessao(f: (s: Sessao | null) => void): () => void {
  ouvintes.add(f);
  return () => ouvintes.delete(f);
}

function definirSessao(s: Sessao | null) {
  sessao = s;
  ouvintes.forEach((f) => f(s));
}

/** POST /auth/refresh: troca o cookie por um access token novo (rotação). */
export function renovarSessao(): Promise<Sessao | null> {
  if (!renovacao) {
    renovacao = (async () => {
      for (let tentativa = 0; tentativa < 2; tentativa++) {
        const r = await fetch('/auth/refresh', {
          method: 'POST',
          credentials: 'same-origin',
          headers: { 'X-Requested-With': 'pulsepass' },
        });
        if (r.ok) {
          const s = (await r.json()) as Sessao;
          definirSessao(s);
          return s;
        }
        // Outra aba pode ter acabado de girar o cookie: uma nova tentativa usa o cookie novo.
        await new Promise((ok) => setTimeout(ok, 400));
      }
      definirSessao(null);
      return null;
    })().finally(() => {
      renovacao = null;
    });
  }
  return renovacao;
}

export function entrar(destino = window.location.pathname): void {
  window.location.assign(`/auth/login?destino=${encodeURIComponent(destino)}`);
}

export async function sair(): Promise<void> {
  await fetch('/auth/logout', {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'X-Requested-With': 'pulsepass' },
  });
  definirSessao(null);
}

export interface Opcoes {
  method?: string;
  corpo?: unknown;
  idempotencyKey?: string;
  publico?: boolean;
}

export async function api<T>(caminho: string, op: Opcoes = {}): Promise<T> {
  const executar = async (): Promise<Response> => {
    const headers: Record<string, string> = { Accept: 'application/json' };
    if (op.corpo !== undefined) headers['Content-Type'] = 'application/json';
    if (op.idempotencyKey) headers['Idempotency-Key'] = op.idempotencyKey;
    if (sessao && !op.publico) headers.Authorization = `Bearer ${sessao.accessToken}`;
    return fetch(`/api${caminho}`, {
      method: op.method ?? 'GET',
      headers,
      body: op.corpo === undefined ? undefined : JSON.stringify(op.corpo),
    });
  };
  let r = await executar();
  if (r.status === 401 && !op.publico) {
    const s = await renovarSessao();
    if (s) r = await executar();
  }
  if (!r.ok) {
    let codigo: string | undefined;
    let detalhe: string | undefined;
    try {
      const pd = await r.json();
      codigo = pd.codigo;
      detalhe = pd.detail;
    } catch {
      /* corpo vazio */
    }
    throw new ErroApi(r.status, codigo, mensagemDeErro(codigo, r.status, detalhe));
  }
  if (r.status === 204) return undefined as T;
  const tipo = r.headers.get('Content-Type') ?? '';
  return (tipo.includes('json') ? r.json() : r.blob()) as Promise<T>;
}

/** Baixa um binário autenticado (PDF/PNG) como URL de objeto. */
export async function baixarBlob(caminho: string): Promise<string> {
  const b = await api<Blob>(caminho);
  return URL.createObjectURL(b);
}
