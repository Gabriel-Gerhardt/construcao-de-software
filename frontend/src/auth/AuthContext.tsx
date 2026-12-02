import { createContext, useContext, useEffect, useState, type ReactNode } from 'react';
import { aoMudarSessao, entrar, renovarSessao, sair, sessaoAtual } from '../api/http';
import type { Usuario } from '../lib/papeis';

interface Auth {
  usuario: Usuario | null;
  carregando: boolean;
  entrar: (destino?: string) => void;
  sair: () => Promise<void>;
}

const Contexto = createContext<Auth>({
  usuario: null,
  carregando: true,
  entrar,
  sair,
});

/** Restaura a sessão no carregamento (cookie HttpOnly → access token em memória). */
export function AuthProvider({ children }: { children: ReactNode }) {
  const [usuario, setUsuario] = useState<Usuario | null>(sessaoAtual()?.usuario ?? null);
  const [carregando, setCarregando] = useState(true);

  useEffect(() => {
    const parar = aoMudarSessao((s) => setUsuario(s?.usuario ?? null));
    renovarSessao().finally(() => setCarregando(false));
    // Renova antes de o access token (5 min) expirar.
    const t = setInterval(() => {
      if (sessaoAtual()) void renovarSessao();
    }, 4 * 60 * 1000);
    return () => {
      parar();
      clearInterval(t);
    };
  }, []);

  return (
    <Contexto.Provider value={{ usuario, carregando, entrar, sair }}>{children}</Contexto.Provider>
  );
}

export function useAuth(): Auth {
  return useContext(Contexto);
}
