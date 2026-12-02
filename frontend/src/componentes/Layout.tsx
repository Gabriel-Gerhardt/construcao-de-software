import { NavLink, Outlet } from 'react-router-dom';
import { useAuth } from '../auth/AuthContext';
import { menuPara } from '../lib/papeis';

export function Layout() {
  const { usuario, carregando, entrar, sair } = useAuth();
  return (
    <>
      <header className="topo">
        <NavLink to="/" className="marca">PulsePass</NavLink>
        <nav aria-label="Principal">
          {menuPara(usuario).map((i) => (
            <NavLink key={i.rota} to={i.rota} end={i.rota === '/'}>{i.rotulo}</NavLink>
          ))}
        </nav>
        <div className="conta">
          {carregando ? null : usuario ? (
            <>
              <span title={usuario.email}>{usuario.nome ?? 'Minha conta'}</span>
              <button className="secundario" onClick={() => void sair()}>Sair</button>
            </>
          ) : (
            <button onClick={() => entrar()}>Entrar</button>
          )}
        </div>
      </header>
      <main>
        <Outlet />
      </main>
      <footer>PulsePass · Trabalho acadêmico (PUCRS, Construção de Software 2026/2). Pagamentos simulados.</footer>
    </>
  );
}
