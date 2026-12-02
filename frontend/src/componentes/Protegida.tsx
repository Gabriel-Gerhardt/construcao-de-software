import type { ReactNode } from 'react';
import { useAuth } from '../auth/AuthContext';
import { temPapel, type Papel } from '../lib/papeis';

/** Guarda de rota por papel. O back-end revalida tudo; isto só evita telas inúteis. */
export function Protegida({ papeis, children }: { papeis: Papel[]; children: ReactNode }) {
  const { usuario, carregando, entrar } = useAuth();
  if (carregando) return <p className="carregando">Carregando…</p>;
  if (!usuario) {
    return (
      <section className="aviso">
        <p>Entre para continuar.</p>
        <button onClick={() => entrar()}>Entrar</button>
      </section>
    );
  }
  if (!temPapel(usuario, ...papeis)) {
    return <section className="aviso erro"><p>Você não tem permissão para acessar esta página.</p></section>;
  }
  return <>{children}</>;
}
